# SPDX-License-Identifier: GPL-3.0-only
# Original Android decision adapter. The imported game supplies every menu,
# validation, callback and battle rule; this file supplies cursor/input edges.
module IndigoAndroid
  module BattleAdapter
    BAG_PAGE_SIZE = 120
    # A pocket asked for by the panel is reached by pressing LEFT or RIGHT, as
    # the player would; never more presses than this.
    POCKET_STEPS = 16
    COMMAND_KEYS = %i[LEFT RIGHT UP DOWN].freeze

    def self.read(object, method, fallback = nil)
      object && object.respond_to?(method) ? object.public_send(method) : fallback
    end

    def self.text(value, limit = 240)
      string = value.to_s.dup
      string.force_encoding(Encoding::UTF_8) if string.encoding == Encoding::ASCII_8BIT
      string = string.encode(Encoding::UTF_8, invalid: :replace, undef: :replace)
      string.gsub(/[\x00-\x1f\x7f]/, " ").byteslice(0, limit).to_s.force_encoding(Encoding::UTF_8).scrub
    end

    def self.warn_error(error)
      return if @last_error == error.class.name
      @last_error = error.class.name
      System.puts("INDIGO_BATTLE error=#{error.class.name}") if defined?(System) && System.respond_to?(:puts)
    rescue StandardError
    end

    def self.begin_battle(scene, battle)
      return if @battle.equal?(battle) && @battle_scene.equal?(scene)
      (@contexts || []).each { |entry| dispose_modal_cover(entry) }
      suppress_drawables([])
      @battle = battle
      @battle_scene = scene
      @contexts = []
      @edge = nil
      @suspended = 0
      @fight_turns = {}
      @battle_serial = (@battle_serial || 0) + 1
      @boot_token ||= (Process.clock_gettime(Process::CLOCK_MONOTONIC) * 1_000_000).to_i.to_s(36)
      @battle_id = "b-#{@boot_token}-#{@battle_serial}"
    end

    def self.end_battle(scene)
      return unless scene.equal?(@battle_scene)
      clear_edge
      (@contexts || []).each { |entry| dispose_modal_cover(entry) }
      suppress_drawables([])
      @contexts = []
      @battle = @battle_scene = @battle_id = nil
    end

    def self.active?
      return false unless @battle && @thread.equal?(Thread.current)
      temporary = defined?($game_temp) ? $game_temp : nil
      !temporary || !temporary.respond_to?(:in_battle) || temporary.in_battle
    end

    def self.context
      @contexts && @contexts.last
    end

    def self.with_context(owner, kind, phase, actor = nil, attributes = {})
      return yield unless active?
      parent = context
      entry = { owner: owner, kind: kind, phase: phase,
                actor: actor.nil? ? (parent ? parent[:actor] : -1) : actor,
                ready: false, stamp: 0, can_cancel: true }.merge(attributes)
      @contexts << entry
      begin
        prepare_modal_cover(entry) if %i[party_root item_root].include?(kind)
        yield
      ensure
        clear_edge if @edge && @edge[:context].equal?(entry)
        goal = entry.delete(:pocket_goal)
        finish(goal[:id], "stale") if goal
        dispose_modal_cover(entry)
        @contexts.pop if context.equal?(entry)
        parent[:ready] = false if parent
        refresh_upper_visuals
      end
    end

    def self.suspend
      @suspended = (@suspended || 0) + 1
      context[:ready] = false if context
      refresh_upper_visuals
      yield
    ensure
      @suspended -= 1
      context[:ready] = false if context
      refresh_upper_visuals
    end

    def self.family_root
      return nil unless active? && @contexts
      @contexts.reverse.find { |entry| %i[party_root item_root].include?(entry[:kind]) }
    end

    def self.window(owner, key)
      sprites = owner.instance_variable_get(:@sprites)
      sprites && sprites[key]
    end

    def self.usable_window?(value)
      value && !read(value, :disposed?, false) && read(value, :visible, true)
    end

    def self.companion_visible?
      defined?(PartyAdapter) && PartyAdapter.respond_to?(:battle_companion_visible?) &&
        !!PartyAdapter.battle_companion_visible?
    rescue StandardError => error
      warn_error(error)
      false
    end

    # Rendering only: `visible` stays untouched, because the imported menus and
    # the decision adapter use it to identify an active input window.
    def self.menu_drawables(menu)
      sprites = menu && menu.instance_variable_get(:@sprites)
      sprites.is_a?(Hash) ? sprites.values.compact : []
    end

    def self.decision_drawables(keys)
      drawables = keys.flat_map { |key| menu_drawables(window(@battle_scene, key)) }
      prompt = window(@battle_scene, "enhancedUIPrompts")
      drawables << prompt if prompt
      drawables
    end

    def self.restore_drawable(drawable, properties)
      return if read(drawable, :disposed?, false)
      properties.each do |property, value|
        drawable.public_send("#{property}=", value) if drawable.public_send(property) != value
      end
    rescue StandardError => error
      warn_error(error)
    end

    def self.suppress_drawables(drawables)
      @hidden_drawables ||= {}
      wanted = drawables.select { |drawable|
        drawable && !read(drawable, :disposed?, false) && drawable.respond_to?(:opacity) && drawable.respond_to?(:opacity=)
      }.uniq
      @hidden_drawables.keys.each do |drawable|
        next if wanted.include?(drawable)
        restore_drawable(drawable, @hidden_drawables.delete(drawable))
      end
      wanted.each do |drawable|
        properties = @hidden_drawables[drawable] ||= %i[opacity back_opacity contents_opacity].each_with_object({}) { |property, values|
          if drawable.respond_to?(property) && drawable.respond_to?("#{property}=")
            value = drawable.public_send(property)
            values[property] = value if value.is_a?(Numeric)
          end
        }
        properties.each_key do |property|
          drawable.public_send("#{property}=", 0) unless drawable.public_send(property) == 0
        end
      end
    rescue StandardError => error
      warn_error(error)
    end

    # One private in-memory frame retains the battlefield while the original
    # Party/Bag runs underneath. No menu state or imported resource is changed.
    # If the companion appears after entering a modal, keep the original upper
    # view until the next entry: a late snapshot would contain that very menu.
    def self.prepare_modal_cover(entry)
      return unless companion_visible? && defined?(Graphics) && Graphics.respond_to?(:snap_to_bitmap)
      return unless defined?(Sprite) && defined?(Viewport)
      # mkxp-z composites the current scene for the snapshot. Its native
      # command window can be restored between leaving that loop and entering
      # a modal, so suppress the choices for the actual capture as well.
      begin
        suppress_drawables(decision_drawables(%w[commandWindow fightWindow targetWindow]))
        bitmap = Graphics.snap_to_bitmap
      ensure
        suppress_drawables([])
      end
      return unless bitmap
      viewport = Viewport.new(0, 0, Graphics.width, Graphics.height)
      viewport.z = 1_000_000
      sprite = Sprite.new(viewport)
      sprite.bitmap = bitmap
      sprite.visible = false
      entry[:cover] = { sprite: sprite, viewport: viewport, bitmap: bitmap }
      refresh_upper_visuals
    rescue StandardError => error
      [sprite, viewport, bitmap].compact.each { |resource| resource.dispose unless read(resource, :disposed?, false) }
      warn_error(error)
    end

    def self.dispose_modal_cover(entry)
      cover = entry.delete(:cover)
      return unless cover
      %i[sprite viewport bitmap].each do |key|
        resource = cover[key]
        resource.dispose if resource && !read(resource, :disposed?, false)
      end
    rescue StandardError => error
      warn_error(error)
    end

    # The core calls this immediately before Graphics.update. It also runs at
    # modal boundaries, so closing/losing the companion restores the next frame.
    def self.refresh_upper_visuals
      entry = context
      dual = active? && companion_visible?
      supported = dual && entry && (@suspended || 0) == 0
      kind = entry && entry[:kind]
      native_key = { command: "commandWindow", fight: "fightWindow", target: "targetWindow" }[kind]
      direct = supported && native_key && entry[:owner].equal?(@battle_scene)
      direct = false if direct && @battle_scene.instance_variable_get(:@enhancedUIToggle)
      drawables = []
      if direct
        menu = window(@battle_scene, native_key)
        drawables = decision_drawables([native_key]) if usable_window?(menu)
      end
      suppress_drawables(drawables)
      (@contexts || []).each do |root|
        cover = root[:cover]
        next unless cover && !read(cover[:sprite], :disposed?, false)
        show = supported && %i[party_root item_root party bag bag_party list].include?(kind) &&
               family_root.equal?(root)
        cover[:sprite].visible = !!show
      end
    rescue StandardError => error
      warn_error(error)
      suppress_drawables([])
      (@contexts || []).each { |root| root[:cover][:sprite].visible = false if root[:cover] }
    end

    # `art` carries what the companion needs to draw a choice as the game
    # does: a move's type row in the type pictures and its PP.
    def self.row(label, action, detail = "", enabled = true, delegate = false, art = nil)
      { label: text(label, 128), detail: text(detail), enabled: !!enabled,
        delegate: !!delegate, action: action, art: art }
    end

    def self.move_art(move, battler)
      type = move.respond_to?(:display_type) ? move.display_type(battler) : read(move, :type)
      { "typeIcon" => PartyAdapter.icon_row(GameData::Type, type),
        "pp" => read(move, :pp, 0).to_i, "maxPp" => read(move, :total_pp, 0).to_i }
    rescue StandardError
      nil
    end

    def self.rows(entry)
      owner = entry[:owner]
      case entry[:kind]
      when :command, :list, :scene_list
        result = entry[:labels].each_with_index.map { |label, index|
          label = label.first if label.is_a?(Array)
          row(label, [:cursor, index])
        }
        result.concat(quick_ball_rows(entry)) if entry[:kind] == :command
        result
      when :fight
        battler = @battle.battlers[entry[:actor]]
        result = []
        read(battler, :moves, []).first(8).each_with_index do |move, index|
          next unless move && read(move, :id)
          allowed = @battle.pbCanChooseMove?(entry[:actor], index, false)
          detail = "PP #{read(move, :pp, 0)}/#{read(move, :total_pp, 0)}"
          result << row(read(move, :name), [:cursor, index, read(move, :id)], detail, allowed, false,
                        move_art(move, battler))
        end
        if entry[:special] && read(entry[:window], :mode, 0).to_i > 0
          label = if entry[:special] == :mega then Lang.t("Megaevolución", "Mega Evolution")
                  else Lang.t("Mecánica especial", "Special mechanic")
                  end
          result << row(label, [:key, :ACTION], text(entry[:special]))
        end
        if read(entry[:window], :shiftMode, 0).to_i > 0
          result << row(Lang.t("Cambiar posición", "Shift"), [:key, :SPECIAL])
        end
        result
      when :target
        texts = owner.pbCreateTargetTexts(entry[:actor], entry[:target])
        if read(entry[:target], :num_targets, 1).to_i != 1
          [row(Lang.t("Confirmar objetivos", "Confirm targets"), [:cursor, read(entry[:window], :index, 0)])]
        else
          texts.each_with_index.filter_map do |label, index|
            next if label.nil?
            row(label.empty? ? Lang.t("Posición ", "Position ") + (index + 1).to_s : label, [:cursor, index])
          end
        end
      when :party, :bag_party
        party = owner.instance_variable_get(:@party) || []
        best = entry[:phase] == "switch" ? best_switch(party.first(6)) : nil
        party.first(6).each_with_index.filter_map do |pokemon, index|
          next unless pokemon
          row(read(pokemon, :name), [:party, index, pokemon.object_id],
              "#{Lang.t("PS", "HP")} #{read(pokemon, :hp, 0)}/#{read(pokemon, :totalhp, 0)}", true, false,
              index == best ? { "best" => true } : nil)
        end
      when :bag
        bag_rows(entry)
      else
        []
      end
    end

    def self.bag_rows(entry)
      owner = entry[:owner]
      item_window = entry[:window]
      bag = owner.instance_variable_get(:@bag)
      pockets = bag && bag.instance_variable_get(:@pockets)
      pocket = read(item_window, :pocket, 0).to_i
      contents = pockets && pockets[pocket]
      return [] unless contents.is_a?(Array)
      filter = owner.instance_variable_get(:@filterlist)
      indices = filter ? (filter[pocket] || []) : (0...contents.length).to_a
      pages = [(indices.length.to_f / BAG_PAGE_SIZE).ceil, 1].max
      entry[:page] = [[entry.fetch(:page, read(item_window, :index, 0).to_i / BAG_PAGE_SIZE), 0].max, pages - 1].min
      start = entry[:page] * BAG_PAGE_SIZE
      result = indices.slice(start, BAG_PAGE_SIZE).to_a.each_with_index.filter_map do |source, offset|
        item = contents[source]
        next unless item && item[1].to_i > 0
        data = GameData::Item.try_get(item[0])
        next unless data
        row(data.name, [:bag, start + offset, pocket, source, item[0].to_s], "×#{item[1].to_i}", true, false,
            { "item" => item[0].to_s })
      end
      result << row(Lang.t("Objetos anteriores", "Previous items"), [:page, -1]) if entry[:page] > 0
      result << row(Lang.t("Más objetos", "More items"), [:page, 1]) if entry[:page] + 1 < pages
      result.concat(pocket_rows(pockets, filter, pocket))
      result
    end

    # One choice per pocket that has something the Bag lets the player choose
    # now (its filter's, in battle), and the one shown.
    def self.pocket_rows(pockets, filter, shown)
      (1...pockets.length).filter_map do |number|
        count = (filter ? filter[number] : pockets[number]).to_a.length
        next if count <= 0 && number != shown
        name = pocket_name(number) || Lang.t("Bolsillo ", "Pocket ") + number.to_s
        row(name, [:pocket, number], count.to_s, true, false, { "pocket" => number, "current" => number == shown })
      end
    end

    # Which way round the pockets the asked-for one is nearer, counting only
    # the pockets that LEFT and RIGHT stop at.
    def self.pocket_key(entry, target)
      bag = entry[:owner].instance_variable_get(:@bag)
      pockets = bag && bag.instance_variable_get(:@pockets)
      filter = entry[:owner].instance_variable_get(:@filterlist)
      last = pockets ? pockets.length - 1 : 0
      current = read(entry[:window], :pocket, 0).to_i
      return :RIGHT unless last > 0 && current.between?(1, last)
      stops = lambda do |number|
        number == target || (filter ? filter[number] : pockets[number]).to_a.length > 0
      end
      right = left = 0
      number = current
      last.times do
        number = number == last ? 1 : number + 1
        right += 1 if stops.call(number)
        break if number == target
      end
      number = current
      last.times do
        number = number == 1 ? last : number - 1
        left += 1 if stops.call(number)
        break if number == target
      end
      left < right ? :LEFT : :RIGHT
    end

    # One press towards the pocket the panel asked for; true while it is on its way.
    def self.step_pocket(entry)
      goal = entry[:pocket_goal]
      return false unless goal
      current = read(entry[:window], :pocket, 0).to_i
      if current == goal[:pocket] || goal[:steps] >= POCKET_STEPS
        entry.delete(:pocket_goal)
        finish(goal[:id], current == goal[:pocket] ? "ok" : "unavailable")
        return false
      end
      goal[:steps] += 1
      arm_edge(entry, nil, goal[:key])
      true
    end

    # The pocket's name as the Bag shows it (Settings.bag_pocket_names is 1-based by pocket).
    def self.pocket_name(pocket)
      return nil unless pocket > 0 && defined?(Settings) && Settings.respond_to?(:bag_pocket_names)
      name = Settings.bag_pocket_names[pocket - 1]
      name ? text(name, 40) : nil
    rescue StandardError
      nil
    end

    # Where the battler stands in the player's party, for the panel to show its icon; nil when it is not the player's.
    def self.party_slot(battler)
      pokemon = battler ? read(battler, :pokemon) : nil
      party = defined?($player) && $player ? read($player, :party, []) : []
      return nil unless pokemon && party.is_a?(Array)
      slot = party.index { |member| member.equal?(pokemon) }
      slot && slot < 6 ? slot : nil
    rescue StandardError
      nil
    end

    def self.busy_snapshot(entry = context)
      actor = entry ? entry[:actor].to_i : -1
      battler = actor >= 0 ? read(@battle, :battlers, [])[actor] : nil
      { "battleId" => @battle_id, "decisionId" => nil, "phase" => "busy",
        "turn" => [read(@battle, :turnCount, 0).to_i, 0].max,
        "actorIndex" => actor, "actorName" => battler ? text(read(battler, :name), 128) : nil,
        "actorParty" => party_slot(battler),
        "prompt" => Lang.t("Continúa en la pantalla del juego.", "Continue on the game screen."), "canCancel" => false,
        "cursorToken" => nil, "options" => [], "info" => info(entry) }
    end

    # ---------------------------------------------------------------- INFO
    # What the panel shows while the game tells the battle, as PokeDaisy's
    # INFO view: the Pokémon on the field, how hard the player's moves hit the
    # first opponent by the game's own type chart, and what that opponent is
    # weak to, resists or is immune to. Abilities, items and weather are not
    # counted. Everything is read; nothing in the battle changes.

    def self.normal_effective
      return 1.0 unless defined?(Effectiveness)
      if Effectiveness.const_defined?(:NORMAL_EFFECTIVE_MULTIPLIER)
        Effectiveness::NORMAL_EFFECTIVE_MULTIPLIER.to_f
      elsif Effectiveness.const_defined?(:NORMAL_EFFECTIVE)
        Effectiveness::NORMAL_EFFECTIVE.to_f
      else
        1.0
      end
    end

    # How many quarters of normal damage a type does to these types (0, 1, 2, 4, 8 or 16); nil without a chart.
    def self.quarters(type, targets)
      return nil if type.nil? || targets.empty? || !defined?(Effectiveness) || !Effectiveness.respond_to?(:calculate)
      (Effectiveness.calculate(type, *targets).to_f / normal_effective * 4).round.clamp(0, 16)
    rescue StandardError
      nil
    end

    def self.battler_types(battler)
      types = battler.respond_to?(:pbTypes) ? battler.pbTypes(true) : read(battler, :types, [])
      Array(types).compact.uniq.first(3)
    rescue StandardError
      []
    end

    def self.fighter(battler, own)
      pokemon = read(battler, :displayPokemon) || read(battler, :pokemon)
      hp = read(battler, :hp, 0).to_i
      total = [read(battler, :totalhp, 1).to_i, 1].max
      status = read(battler, :status)
      icon = begin
        pokemon && pokemon.respond_to?(:form_simple) ? PartyAdapter.icon_path(pokemon) : nil
      rescue StandardError
        nil
      end
      entry = {
        "name" => text(read(battler, :name), 64), "level" => read(battler, :level, 0).to_i.clamp(0, 999),
        "types" => battler_types(battler).filter_map { |type| PartyAdapter.icon_row(GameData::Type, type) },
        "status" => status && status != :NONE ? PartyAdapter.icon_row(GameData::Status, status) : nil,
        "hpPercent" => (hp * 100.0 / total).ceil.clamp(0, 100), "icon" => icon
      }
      if own
        entry["hp"] = hp.clamp(0, total)
        entry["totalHp"] = total
        entry["slot"] = party_slot(battler)
      end
      entry
    end

    def self.matchup(types)
      key = types.map(&:to_s).join(",")
      return @matchups[key] if @matchups && @matchups.key?(key)
      result = { "weak" => [], "resist" => [], "immune" => [] }
      if !types.empty? && defined?(GameData::Type)
        GameData::Type.each do |type|
          next if read(type, :pseudo_type, false)
          times = quarters(type.id, types)
          row = PartyAdapter.icon_row(GameData::Type, type.id)
          next unless times && row
          if times.zero? then result["immune"] << row
          elsif times >= 8 then result["weak"] << { "type" => row, "times" => times / 4 }
          elsif times < 4 then result["resist"] << row
          end
        end
        result["weak"].sort_by! { |weak| -weak["times"] }
      end
      @matchups = {} if !@matchups || @matchups.length > 32
      @matchups[key] = result
    end

    # Battle::Battler::STAT_STAGE_MULTIPLIERS and _DIVISORS, from -6 to +6.
    STAGE_MULTIPLIERS = [2, 2, 2, 2, 2, 2, 2, 3, 4, 5, 6, 7, 8].freeze
    STAGE_DIVISORS = [8, 7, 6, 5, 4, 3, 2, 2, 2, 2, 2, 2, 2].freeze

    def self.staged(value, stage)
      index = (stage.to_i + 6).clamp(0, 12)
      [(value.to_f * STAGE_MULTIPLIERS[index] / STAGE_DIVISORS[index]).floor, 1].max
    end

    def self.stage(battler, stat)
      stages = read(battler, :stages)
      stages.respond_to?(:[]) ? stages[stat].to_i : 0
    end

    def self.has_ability?(battler, ability)
      battler.respond_to?(:hasActiveAbility?) && battler.hasActiveAbility?(ability) ? true : false
    rescue StandardError
      false
    end

    # The damage +move+ would do to +target+ as [least, most] HP, by the
    # game's own formula (Battle::Move#pbCalcDamage) with the stat stages, the
    # same-type bonus, the type chart (+times+ in quarters), a burn and the
    # weather, over the random 85-100%. Critical hits, abilities other than
    # Adaptability and Guts, held items and field effects are left out, so it
    # is an estimate. Nothing is called that rolls the battle's dice. nil for
    # status moves and moves whose power the move itself decides.
    def self.damage_range(move, user, target, type, times)
      return nil if times.nil? || !user || !target || read(move, :statusMove?, true)
      power = read(move, :power, 0).to_i
      return nil if power <= 1
      return [0, 0] if times.zero?
      special = move.respond_to?(:specialMove?) ? !!move.specialMove?(type) : false
      attack = special ? staged(read(user, :spatk, 1), stage(user, :SPECIAL_ATTACK))
                       : staged(read(user, :attack, 1), stage(user, :ATTACK))
      defense = special ? staged(read(target, :spdef, 1), stage(target, :SPECIAL_DEFENSE))
                        : staged(read(target, :defense, 1), stage(target, :DEFENSE))
      level = read(user, :level, 1).to_i
      base = ((((2.0 * level / 5) + 2).floor * power * attack / defense).floor / 50).floor + 2
      multiplier = times / 4.0
      if type && user.respond_to?(:pbHasType?) && user.pbHasType?(type)
        multiplier *= has_ability?(user, :ADAPTABILITY) ? 2.0 : 1.5
      end
      if !special && read(user, :status) == :BURN && read(move, :damageReducedByBurn?, true) &&
         !has_ability?(user, :GUTS)
        multiplier *= 0.5
      end
      case read(user, :effectiveWeather)
      when :Sun, :HarshSun
        multiplier *= 1.5 if type == :FIRE
        multiplier *= 0.5 if type == :WATER
      when :Rain, :HeavyRain
        multiplier *= 1.5 if type == :WATER
        multiplier *= 0.5 if type == :FIRE
      end
      [[(base * 0.85 * multiplier).floor, 1].max, [(base * multiplier).floor, 1].max]
    rescue StandardError
      nil
    end

    # The estimate as a share of the target's HP: [least %, most %] and
    # whether it knocks out what is left (2 surely, 1 maybe, 0 not).
    def self.damage_share(range, target)
      return nil unless range
      total = [read(target, :totalhp, 1).to_i, 1].max
      hp = read(target, :hp, 0).to_i
      ko = range[0] >= hp ? 2 : range[1] >= hp ? 1 : 0
      [[(range[0] * 100.0 / total).floor, (range[1] * 100.0 / total).ceil].map { |share| share.clamp(0, 999) }, ko]
    end

    # The party member to send out against the first opponent standing: the
    # one whose moves hit its types hardest (with the same-type bonus) for
    # how hard its types are hit by the opponent's, among those who can come
    # in. Only what the player sees counts: types, never the opponent's
    # moves. The slot, or nil when no one is clearly better than the rest.
    def self.best_switch(party)
      battlers = Array(read(@battle, :battlers, [])).compact
      foe = battlers.find { |battler| read(battler, :index, 0).to_i.odd? && !read(battler, :fainted?, false) }
      foe_types = foe ? battler_types(foe) : []
      return nil if foe_types.empty?
      out = battlers.select { |battler| read(battler, :index, 0).to_i.even? }.map { |battler| read(battler, :pokemon) }
      scores = party.each_with_index.filter_map do |pokemon, index|
        next if !pokemon || read(pokemon, :egg?, false) || read(pokemon, :hp, 0).to_i <= 0
        next if out.any? { |own| own.equal?(pokemon) }
        types = Array(read(pokemon, :types, [])).compact.uniq
        attack = Array(read(pokemon, :moves, [])).compact.filter_map { |move|
          next if read(move, :power, 0).to_i <= 0 || read(move, :category, 0).to_i == 2
          type = read(move, :type)
          times = quarters(type, foe_types)
          times && times * (types.include?(type) ? 1.5 : 1.0)
        }.max || 0
        hit = foe_types.filter_map { |type| quarters(type, types) }.max || 4
        share = read(pokemon, :hp, 0).to_f / [read(pokemon, :totalhp, 1).to_i, 1].max
        [index, attack / [hit, 1].max.to_f, share]
      end
      return nil if scores.length < 2
      ranked = scores.sort_by { |index, score, share| [-score, -share, index] }
      ranked[0][1] > ranked[1][1] ? ranked[0][0] : nil
    rescue StandardError => error
      warn_error(error)
      nil
    end

    # ---------------------------------------------------------------- quick Poké Ball
    # The Poké Balls of the Bag, as the game's own quick-ball menu (Deluxe
    # Battle Kit) lists them, offered beside the commands whenever the game
    # would offer that menu: a wild battle against one Pokémon, with balls in
    # the Bag. They come in the pocket's order, the one the menu opens on
    # (the last thrown) marked current. Throwing one goes through the game as
    # that menu does: the game's checks (and its messages), the ball
    # registered as the action, remembered as the last one, and the Bag
    # command confirmed.
    QUICK_BALLS = 32

    def self.quick_balls(actor)
      return [] unless @battle.respond_to?(:pbCanUsePokeBall?) && @battle.pbCanUsePokeBall?(actor)
      bag = defined?($bag) ? $bag : nil
      return [] unless bag.respond_to?(:get_ball_pocket)
      pocket = bag.get_ball_pocket
      return [] unless pocket.is_a?(Integer) && pocket > 0
      items = Array(Array(read(bag, :pockets, []))[pocket])
      battler = read(@battle, :battlers, [])[actor]
      target = battler.respond_to?(:pbDirectOpposing) ? battler.pbDirectOpposing(true) : nil
      return [] if items.empty? || !target
      viewed = bag.respond_to?(:last_viewed_index) ? bag.last_viewed_index(pocket).to_i : 0
      balls = items.each_with_index.filter_map do |(item, quantity), index|
        next unless item && quantity.to_i > 0
        { item: item, quantity: quantity.to_i, pocket: pocket, index: index, target: target, current: index == viewed }
      end
      balls.first[:current] = true if balls.any? && balls.none? { |ball| ball[:current] }
      if balls.length > QUICK_BALLS
        # Too many to list: the current one stays among those offered.
        current = balls.find { |ball| ball[:current] }
        balls = balls.first(QUICK_BALLS)
        balls[-1] = current unless balls.include?(current)
      end
      balls
    rescue StandardError => error
      warn_error(error)
      []
    end

    def self.quick_ball_rows(entry)
      quick_balls(entry[:actor]).map do |ball|
        data = defined?(GameData::Item) ? GameData::Item.try_get(ball[:item]) : nil
        name = data ? read(data, :name, ball[:item]) : ball[:item]
        art = { "item" => text(ball[:item], 64), "quick" => true }
        art["current"] = true if ball[:current]
        row(name, [:ball, ball[:item]], "×#{ball[:quantity]}", true, false, art)
      end
    end

    def self.throw_quick_ball(entry, id, item)
      ball = quick_balls(entry[:actor]).find { |candidate| candidate[:item] == item }
      return finish(id, "stale") unless ball
      target = ball[:target]
      scene = entry[:owner]
      unless ItemHandlers.triggerCanUseInBattle(item, read(target, :pokemon), target, nil, true, @battle, scene)
        # The game said why; bring its command box back, as its own menu does.
        if scene.respond_to?(:pbShowWindow) && defined?(Battle::Scene::COMMAND_BOX)
          scene.pbShowWindow(Battle::Scene::COMMAND_BOX)
        end
        return finish(id, "unavailable")
      end
      return finish(id, "unavailable") unless @battle.pbRegisterItem(entry[:actor], item, read(target, :index))
      $bag.set_last_viewed_index(ball[:pocket], ball[:index])
      # Battle#pbItemMenu ends the choice when a ball is registered: Bag it is.
      entry[:window].index = 1
      arm_edge(entry, id, :USE)
    end

    def self.info(entry = context)
      battlers = Array(read(@battle, :battlers, [])).compact
      return nil if battlers.empty?
      standing = battlers.reject { |battler| read(battler, :fainted?, false) }
      own = standing.select { |battler| read(battler, :index, 0).to_i.even? }.first(3)
      foes = standing.select { |battler| read(battler, :index, 0).to_i.odd? }.first(3)
      actor_index = entry ? entry[:actor].to_i : -1
      actor = own.find { |battler| read(battler, :index).to_i == actor_index } || own.first
      foe = foes.first
      foe_types = foe ? battler_types(foe) : []
      moves = actor ? Array(read(actor, :moves, [])).first(4).compact.filter_map do |move|
        next unless read(move, :id)
        type = move.respond_to?(:display_type) ? move.display_type(actor) : read(move, :type)
        damaging = !read(move, :statusMove?, false)
        times = damaging ? quarters(type, foe_types) : nil
        result = { "name" => text(read(move, :name), 64), "typeIcon" => PartyAdapter.icon_row(GameData::Type, type),
                   "pp" => read(move, :pp, 0).to_i.clamp(0, 999), "maxPp" => read(move, :total_pp, 0).to_i.clamp(0, 999),
                   "power" => damaging ? read(move, :power, 0).to_i.clamp(0, 999) : 0, "damaging" => damaging,
                   "quarters" => times }
        share = damaging ? damage_share(damage_range(move, actor, foe, type, times), foe) : nil
        result.merge!("damage" => share[0], "ko" => share[1]) if share
        result
      end : []
      { "player" => own.map { |battler| fighter(battler, true) },
        "foe" => foes.map { |battler| fighter(battler, false) },
        "moves" => moves, "matchup" => matchup(foe_types) }
    rescue StandardError => error
      warn_error(error)
      nil
    end

    def self.snapshot
      return nil unless active?
      entry = context
      return busy_snapshot(entry) unless entry && entry[:ready] && (@suspended || 0) == 0 && !@edge
      if %i[command fight].include?(entry[:kind]) && @battle_scene.instance_variable_get(:@enhancedUIToggle)
        return busy_snapshot(entry)
      end
      choices = rows(entry).first(128)
      return busy_snapshot(entry) if choices.empty?
      base = busy_snapshot(entry)
      base["phase"] = entry[:phase]
      base["prompt"] = text(entry[:prompt])
      base["canCancel"] = !!entry[:can_cancel]
      base["mode"] = entry[:mode].to_i.clamp(0, 9) if entry[:kind] == :command
      if entry[:kind] == :bag
        pocket = pocket_name(read(entry[:window], :pocket, 0).to_i)
        base["prompt"] = "#{pocket} · #{base["prompt"]}" if pocket
      end
      # Do not retain `base`: its envelope/options are filled below. Holding the
      # mutable envelope would change this fingerprint after storing it.
      fingerprint = [base["phase"], base["turn"], base["actorIndex"], base["actorName"],
                     base["prompt"], base["canCancel"], choices, entry[:stamp]]
      if entry[:fingerprint] != fingerprint
        @decision_serial = (@decision_serial || 0) + 1
        entry[:decision_id] = "d#{@decision_serial}"
        entry[:fingerprint] = fingerprint
      end
      base["decisionId"] = entry[:decision_id]
      entry[:actions] = {}
      base["options"] = choices.each_with_index.map do |choice, index|
        token = "#{entry[:decision_id]}-o#{index}"
        entry[:actions][token] = choice
        option = { "token" => token, "label" => choice[:label], "enabled" => choice[:enabled],
                   "detail" => choice[:detail], "delegate" => choice[:delegate] }
        choice[:art] ? option.merge(choice[:art]) : option
      end
      cursor = if %i[party bag_party].include?(entry[:kind])
                 entry[:owner].instance_variable_get(:@activecmd)
               else
                 read(entry[:window], :index)
               end
      base["cursorToken"] = entry[:actions].find { |_token, choice|
        %i[cursor party bag].include?(choice[:action][0]) && choice[:action][1] == cursor
      }&.first
      base
    rescue StandardError => error
      warn_error(error)
      busy_snapshot
    end

    def self.finish(id, code)
      return unless id
      PartyAdapter.finish_command(id, code) if defined?(PartyAdapter) && PartyAdapter.respond_to?(:finish_command)
    rescue StandardError => error
      warn_error(error)
    end

    def self.responsive(entry)
      return unless context.equal?(entry) && (@suspended || 0) == 0 && @thread.equal?(Thread.current)
      entry[:ready] = true
      return if @edge || step_pocket(entry)
      return if !defined?(PartyAdapter) || !PartyAdapter.respond_to?(:take_battle_choice)
      # The core receives requests during its throttled Graphics poll. Keep
      # normal modal frames cheap, especially for a large imported Bag.
      if PartyAdapter.respond_to?(:battle_choice_pending?)
        return unless PartyAdapter.battle_choice_pending?
      end
      live = snapshot
      return unless live && live["decisionId"]
      request = PartyAdapter.take_battle_choice(live)
      return unless request
      id, token = request
      if token == "cancel"
        return finish(id, "invalid") unless entry[:can_cancel]
        arm_edge(entry, id, :BACK)
        return
      end
      choice = entry[:actions] && entry[:actions][token]
      return finish(id, "stale") unless choice
      return finish(id, "unavailable") unless choice[:enabled]
      operation, value = choice[:action]
      case operation
      when :page
        entry[:page] += value
        entry[:stamp] += 1
        finish(id, "ok")
      when :pocket
        return finish(id, "ok") if read(entry[:window], :pocket, 0).to_i == value
        entry[:pocket_goal] = { id: id, pocket: value, key: pocket_key(entry, value), steps: 0 }
        step_pocket(entry)
      when :key
        arm_edge(entry, id, value)
      when :party
        entry[:owner].pbSelect(value)
        arm_edge(entry, id, :USE)
      when :bag
        entry[:window].index = value
        entry[:owner].pbRefreshIndexChanged
        arm_edge(entry, id, :USE)
      when :cursor
        entry[:window].index = value
        arm_edge(entry, id, :USE)
      when :ball
        throw_quick_ball(entry, id, value)
      else
        finish(id, "invalid")
      end
    rescue StandardError => error
      warn_error(error)
      finish(id, "error") if defined?(id) && id
    end

    def self.arm_edge(entry, id, key)
      return finish(id, "unavailable") unless defined?(Input) && Input.const_defined?(key)
      entry[:ready] = false
      @edge = { context: entry, id: id, key: Input.const_get(key), consumed: false }
    end

    def self.input_trigger(key)
      edge = @edge
      return nil unless edge && @thread.equal?(Thread.current)
      return nil unless context.equal?(edge[:context]) && (@suspended || 0) == 0
      return false if edge[:consumed] || key != edge[:key]
      edge[:consumed] = true
      edge[:context][:stamp] += 1
      finish(edge[:id], "ok")
      true
    end

    # A new frame of input: the edge armed for the last one is over.
    def self.input_frame
      @command_moved = false
      clear_edge
    end

    # The companion shows the commands in the fourth generation's layout:
    # Fight across the top, and Bag, Run (in the middle) and Party beneath.
    # Where the d-pad goes from `index` in it, as the panel moves; nil to stay.
    def self.command_step(index, direction, count)
      row = [1, 3, 2]
      position = row.index(index)
      target = if index.zero?
                 { DOWN: count > 3 ? 3 : (count > 1 ? 1 : nil), LEFT: 1, RIGHT: 2 }[direction]
               elsif position
                 case direction
                 when :UP then 0
                 when :LEFT then row[0...position].reverse.find { |candidate| candidate < count }
                 when :RIGHT then row[(position + 1)..].find { |candidate| candidate < count }
                 end
               end
      target && target < count ? target : nil
    end

    # With the commands on the companion, a d-pad press on the game moves the
    # game's cursor the way the panel shows them instead of round the game's
    # own two-by-two grid. Returns whether the press still goes to the game.
    def self.command_trigger(key)
      return true unless @thread.equal?(Thread.current) && !@edge && (@suspended || 0).zero?
      entry = context
      return true unless entry && entry[:kind] == :command && entry[:ready] && companion_visible?
      return true if @battle_scene && @battle_scene.instance_variable_get(:@enhancedUIToggle)
      direction = COMMAND_KEYS.find { |name| Input.const_defined?(name) && Input.const_get(name) == key }
      return true unless direction
      window = entry[:window]
      count = entry[:labels].to_a.length
      return true unless window && count.between?(1, 4)
      return false if @command_moved
      @command_moved = true
      target = command_step(read(window, :index, 0).to_i, direction, count)
      window.index = target if target
      false
    rescue StandardError => error
      warn_error(error)
      true
    end

    # With the companion on a screen of its own, each Pokémon's first command
    # menu of a turn starts on Fight, as on the bottom screen of the
    # 4th-generation games: the panel takes the controller there and starts on
    # the game's cursor. Within the turn the game keeps its own memory, so
    # backing out of the Bag returns to Bag. Essentials reads the cursor from
    # @lastCmd as the menu opens.
    def self.start_on_fight(scene, actor)
      return unless active? && scene.equal?(@battle_scene) && companion_visible?
      last = scene.instance_variable_get(:@lastCmd)
      return unless last.is_a?(Array) && actor.is_a?(Integer) && actor >= 0 && actor < last.length
      turn = read(@battle, :turnCount, 0).to_i
      @fight_turns ||= {}
      return if @fight_turns[actor] == turn
      @fight_turns[actor] = turn
      last[actor] = 0
    rescue StandardError => error
      warn_error(error)
    end

    def self.edge_active?
      @edge && @thread.equal?(Thread.current) && context.equal?(@edge[:context]) && (@suspended || 0) == 0
    end

    def self.clear_edge
      edge = @edge
      @edge = nil
      finish(edge[:id], "unavailable") if edge && !edge[:consumed]
    end

    def self.before_scene_frame(scene, value)
      entry = context
      return unless entry && entry[:owner].equal?(scene)
      expected = case entry[:kind]
                 when :command then window(scene, "commandWindow")
                 when :fight then window(scene, "fightWindow")
                 when :target then window(scene, "targetWindow")
                 when :scene_list then value if defined?(Window_CommandPokemon) && value.is_a?(Window_CommandPokemon)
                 end
      entry[:ready] = false unless expected && value.equal?(expected)
    end

    def self.scene_frame(scene, value)
      entry = context
      return unless entry && entry[:owner].equal?(scene)
      expected = case entry[:kind]
                 when :command then window(scene, "commandWindow")
                 when :fight then window(scene, "fightWindow")
                 when :target then window(scene, "targetWindow")
                 when :scene_list then value if defined?(Window_CommandPokemon) && value.is_a?(Window_CommandPokemon)
                 end
      return unless expected && expected.equal?(value) && usable_window?(expected)
      if entry[:kind] == :scene_list && read(window(scene, "messageWindow"), :busy?, false)
        entry[:ready] = false
        return
      end
      entry[:window] = expected
      responsive(entry)
    end

    def self.capture_window(value)
      entry = context
      return unless entry && entry[:kind] == :list
      entry[:window] = value if !entry[:window] || read(entry[:window], :disposed?, false)
    end

    def self.family_frame(scene)
      entry = context
      return unless entry && entry[:owner].equal?(scene)
      case entry[:kind]
      when :party, :bag_party
        responsive(entry)
      when :bag
        entry[:window] = window(scene, "itemlist")
        responsive(entry) if usable_window?(entry[:window]) && !read(entry[:window], :sorting, false)
      when :list
        responsive(entry) if usable_window?(entry[:window])
      end
    end

    module InputHook
      def update(*arguments, &block)
        IndigoAndroid::BattleAdapter.input_frame
        super
      end

      def trigger?(key)
        value = IndigoAndroid::BattleAdapter.input_trigger(key)
        return value unless value.nil?
        pressed = super
        pressed ? IndigoAndroid::BattleAdapter.command_trigger(key) : pressed
      end

      def repeat?(key)
        IndigoAndroid::BattleAdapter.edge_active? ? false : super
      end
    end

    module WindowHook
      def update(*arguments, &block)
        result = super
        IndigoAndroid::BattleAdapter.capture_window(self)
        result
      end
    end

    module SceneHook
      def pbStartBattle(battle, *arguments, &block)
        IndigoAndroid::BattleAdapter.begin_battle(self, battle)
        super
      end

      def pbEndBattle(*arguments, &block)
        super
      ensure
        IndigoAndroid::BattleAdapter.end_battle(self)
      end

      def pbCommandMenuEx(actor, labels, mode = 0, &block)
        IndigoAndroid::BattleAdapter.start_on_fight(self, actor)
        IndigoAndroid::BattleAdapter.with_context(self, :command, "command", actor,
          labels: labels.drop(1).first(4), prompt: labels[0], can_cancel: mode > 0, mode: mode) { super }
      end

      def pbFightMenu(actor, special = nil, &block)
        IndigoAndroid::BattleAdapter.with_context(self, :fight, "fight", actor,
          special: special, prompt: Lang.t("Elige un movimiento.", "Choose a move.")) { super }
      end

      def pbChooseTarget(actor, target, visible = nil, &block)
        IndigoAndroid::BattleAdapter.with_context(self, :target, "target", actor,
          target: target, prompt: Lang.t("Elige un objetivo.", "Choose a target.")) { super }
      end

      def pbPartyScreen(actor, can_cancel = false, mode = 0, &block)
        IndigoAndroid::BattleAdapter.with_context(self, :party_root, "switch", actor,
          can_cancel: can_cancel, prompt: Lang.t("Elige un Pokémon.", "Choose a Pokémon.")) { super }
      end

      def pbItemMenu(actor, first_action, &block)
        IndigoAndroid::BattleAdapter.with_context(self, :item_root, "item", actor,
          prompt: Lang.t("Elige un objeto.", "Choose an item.")) { super }
      end

      def pbShowCommands(prompt, labels, default_value, &block)
        IndigoAndroid::BattleAdapter.with_context(self, :scene_list, "message", nil,
          labels: labels, prompt: prompt, can_cancel: default_value >= 0) { super }
      end

      def pbUpdate(value = nil, &block)
        IndigoAndroid::BattleAdapter.before_scene_frame(self, value)
        result = super
        IndigoAndroid::BattleAdapter.scene_frame(self, value)
        result
      end
    end

    module PartyHook
      def pbChoosePokemon(*arguments, &block)
        root = IndigoAndroid::BattleAdapter.family_root
        return super unless root
        phase = root[:kind] == :party_root ? "switch" : "item"
        IndigoAndroid::BattleAdapter.with_context(self, :party, phase, root[:actor],
          prompt: Lang.t("Elige un Pokémon.", "Choose a Pokémon."), can_cancel: root[:can_cancel]) { super }
      end

      def pbShowCommands(prompt, labels, index = 0, &block)
        root = IndigoAndroid::BattleAdapter.family_root
        return super unless root
        phase = root[:kind] == :party_root ? "switch" : "item"
        IndigoAndroid::BattleAdapter.with_context(self, :list, phase, root[:actor],
          labels: labels, prompt: prompt) { super }
      end

      def update(*arguments, &block)
        result = super
        IndigoAndroid::BattleAdapter.family_frame(self)
        result
      end
    end

    module BagHook
      # Añil's effective battle Bag keeps its own party lane, rather than
      # constructing PokemonParty_Scene for an item's recipient.
      def pbChoosePoke(option, switching = false, &block)
        root = IndigoAndroid::BattleAdapter.family_root
        return super unless root && root[:kind] == :item_root && option == 0
        IndigoAndroid::BattleAdapter.with_context(self, :bag_party, "item", root[:actor],
          prompt: Lang.t("Elige el destinatario del objeto.", "Choose who gets the item.")) { super }
      end

      def pbChoosePokemon(*arguments, &block)
        root = IndigoAndroid::BattleAdapter.family_root
        return super unless root && root[:kind] == :item_root
        IndigoAndroid::BattleAdapter.with_context(self, :bag_party, "item", root[:actor],
          prompt: Lang.t("Elige un Pokémon.", "Choose a Pokémon.")) { super }
      end

      def pbChooseItem(*arguments, &block)
        root = IndigoAndroid::BattleAdapter.family_root
        return super unless root && root[:kind] == :item_root
        IndigoAndroid::BattleAdapter.with_context(self, :bag, "item", root[:actor],
          prompt: Lang.t("Elige un objeto.", "Choose an item.")) { super }
      end

      def pbShowCommands(prompt, labels, index = 0, &block)
        root = IndigoAndroid::BattleAdapter.family_root
        return super unless root && root[:kind] == :item_root
        IndigoAndroid::BattleAdapter.with_context(self, :list, "item", root[:actor],
          labels: labels, prompt: prompt) { super }
      end

      def pbUpdate(*arguments, &block)
        result = super
        IndigoAndroid::BattleAdapter.family_frame(self)
        result
      end
    end

    # These auxiliary modals keep their original upper-screen controls. They
    # must not expose the enclosing choice while a message/summary is waiting.
    module PartyAuxiliaryHook
      %i[pbDisplay pbDisplayConfirm pbSummary pbChooseNumber].each do |method|
        define_method(method) do |*arguments, &block|
          IndigoAndroid::BattleAdapter.suspend { super(*arguments, &block) }
        end
      end
    end

    module BagAuxiliaryHook
      %i[pbDisplay pbConfirm pbChooseNumber pbSummary].each do |method|
        define_method(method) do |*arguments, &block|
          IndigoAndroid::BattleAdapter.suspend { super(*arguments, &block) }
        end
      end
    end

    def self.install!
      return unless defined?(Battle::Scene) && defined?(Input)
      @thread = Thread.current
      [[Battle::Scene, SceneHook], [Input.singleton_class, InputHook]].each do |type, hook|
        type.prepend(hook) unless type.ancestors.include?(hook)
      end
      if defined?(Window_CommandPokemon)
        Window_CommandPokemon.prepend(WindowHook) unless Window_CommandPokemon.ancestors.include?(WindowHook)
      end
      if defined?(PokemonParty_Scene)
        PokemonParty_Scene.prepend(PartyHook) unless PokemonParty_Scene.ancestors.include?(PartyHook)
        PokemonParty_Scene.prepend(PartyAuxiliaryHook) unless PokemonParty_Scene.ancestors.include?(PartyAuxiliaryHook)
      end
      if defined?(PokemonBag_Scene)
        PokemonBag_Scene.prepend(BagHook) unless PokemonBag_Scene.ancestors.include?(BagHook)
        PokemonBag_Scene.prepend(BagAuxiliaryHook) unless PokemonBag_Scene.ancestors.include?(BagAuxiliaryHook)
      end
    end
  end
end
