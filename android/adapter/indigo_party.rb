# SPDX-License-Identifier: GPL-3.0-only
# Original panel adapter for the user's imported Essentials game.
# No game source/assets are included here. Called only on the Ruby game thread.
module IndigoAndroid
  module PartyAdapter
    INTERVAL = 0.2
    BATTLE_INTERVAL = 0.1
    MAX_BYTES = 64 * 1024
    METRICS_INTERVAL = 10.0
    METRICS_SAMPLES = 512

    def self.clock
      Process.clock_gettime(Process::CLOCK_MONOTONIC)
    end

    def self.text(value, limit = 96)
      string = value.to_s.dup
      # Some legacy Marshal strings carry UTF-8 bytes tagged as ASCII-8BIT.
      string.force_encoding(Encoding::UTF_8) if string.encoding == Encoding::ASCII_8BIT
      string = string.encode(Encoding::UTF_8, invalid: :replace, undef: :replace)
      string = string.gsub(/[\x00-\x1f\x7f]/, " ")
      string.byteslice(0, limit).to_s.force_encoding(Encoding::UTF_8).scrub
    end

    def self.json(value)
      case value
      when Hash
        "{" + value.map { |key, entry| json(key.to_s) + ":" + json(entry) }.join(",") + "}"
      when Array
        "[" + value.map { |entry| json(entry) }.join(",") + "]"
      when String
        '"' + value.gsub(/["\\\x00-\x1f]/) { |char|
          case char
          when '"' then '\\"'
          when "\\" then "\\\\"
          else "\\u%04x" % char.ord
          end
        } + '"'
      when Integer then value.to_s
      when Float then value.finite? ? value.to_s : "null"
      when true then "true"
      when false then "false"
      when nil then "null"
      else raise TypeError, "Unsupported snapshot value"
      end
    end

    def self.read(object, method, fallback = nil)
      object && object.respond_to?(method) ? object.public_send(method) : fallback
    end

    def self.localized(registry, id)
      return nil if id.nil?
      entry = registry.try_get(id)
      entry ? text(entry.name) : text(id)
    end

    # The row of a registry entry in the game's icon sheets (types.png, statuses.png).
    def self.icon_row(registry, id)
      entry = id.nil? ? nil : registry.try_get(id)
      row = entry && entry.respond_to?(:icon_position) ? entry.icon_position : nil
      row.is_a?(Integer) && row.between?(0, 63) ? row : nil
    rescue StandardError
      nil
    end

    # The status icon the party screen shows: fainted, a status, or Pokérus,
    # with the same rows the game uses in statuses.png.
    def self.status_icon(copy, status_id)
      return nil unless defined?(GameData::Status) && GameData::Status.respond_to?(:count)
      if read(copy, :fainted?, false)
        GameData::Status.count - 1
      elsif status_id && status_id != :NONE
        icon_row(GameData::Status, status_id)
      elsif read(copy, :pokerusStage, 0) == 1
        GameData::Status.count
      end
    rescue StandardError
      nil
    end

    def self.scene_name
      scene = defined?($scene) ? $scene : nil
      name = scene ? scene.class.name.to_s : ""
      return "title" if name.match?(/Scene_(?:Intro|DebugIntro)|PokemonLoad/)
      temporary = defined?($game_temp) ? $game_temp : nil
      return "battle" if read(temporary, :in_battle, false)
      return "menu" if read(temporary, :in_menu, false) || read(temporary, :in_storage, false)
      return "overworld" if name == "Scene_Map"
      scene ? "unknown" : "loading"
    end

    def self.loaded_player(scene)
      return nil if ["loading", "title"].include?(scene)
      player = defined?($player) ? $player : nil
      return nil unless player && read(player, :party).is_a?(Array)
      if defined?(SaveData) && SaveData.instance_variable_defined?(:@values)
        value = SaveData.instance_variable_get(:@values).find { |entry| read(entry, :id) == :player }
        return nil if value && !value.loaded?
      end
      return nil unless defined?(GameData::Species) && defined?(GameData::Type) && defined?(GameData::Status)
      player
    end

    def self.session_for(player)
      slot = read(player, :save_slot)
      key = player ? [player.object_id, slot.nil? ? nil : slot.to_s.dup] : [:unloaded]
      if key != @session_key
        @session_key = key
        @session_counter = (@session_counter || 0) + 1
        @boot_token ||= "#{(clock * 1_000_000).to_i.to_s(36)}-#{object_id.to_s(36)}"
        @session_id = "m4-#{@boot_token}-#{@session_counter}"
        @revision = 0
        @accepted_revision = nil
        @accepted_state = nil
        @pending_state = nil
        @pending_json = nil
        @icon_cache = {}
      end
      @session_id
    end

    def self.icon_path(copy)
      # form_simple avoids getForm callbacks and changes to statistics/Pokédex.
      key = [copy.species, copy.form_simple, read(copy, :gender, 0),
             !!read(copy, :shiny?, false), !!read(copy, :shadowPokemon?, false), !!read(copy, :egg?, false)]
      @icon_cache ||= {}
      return @icon_cache[key] if @icon_cache.key?(key)
      path = GameData::Species.icon_filename(*key)
      path = path.to_s.tr("\\", "/") if path
      if path && (!path.start_with?("Graphics/") || path.split("/").include?("..") ||
                  !path.match?(/\.(?:png|bmp|gif|jpe?g)\z/i) || path.bytesize > 512 || path.include?("\0"))
        path = nil
      end
      @icon_cache.shift if @icon_cache.length >= 128
      @icon_cache[key] = path
    end

    def self.member_id(pokemon)
      personal_id = read(pokemon, :personalID)
      "p-#{personal_id.is_a?(Integer) ? personal_id.to_s(16) : 'unknown'}-#{pokemon.object_id.to_s(36)}"
    end

    def self.member(pokemon)
      # These getters memoize level/gender/shininess. A shallow duplicate lets
      # them fill their own scalar caches without changing the imported party.
      copy = pokemon.dup
      status_id = read(copy, :status)
      item = read(copy, :item)
      {
        "id" => member_id(pokemon),
        "name" => text(copy.name, 96),
        "species" => text(copy.speciesName, 96),
        "speciesId" => text(copy.species, 64),
        "level" => copy.level.to_i,
        "hp" => copy.hp.to_i,
        "maxHp" => copy.totalhp.to_i,
        "status" => status_id && status_id != :NONE ? localized(GameData::Status, status_id) : nil,
        "item" => item ? text(item.name, 96) : nil,
        "itemId" => item ? text(item.id, 64) : nil,
        "iconPath" => icon_path(copy),
        "gender" => read(copy, :gender, 2).to_i.clamp(0, 2),
        "shiny" => !!read(copy, :shiny?, false),
        "egg" => !!read(copy, :egg?, false),
        "statusIcon" => status_icon(copy, status_id),
        "types" => copy.types.first(4).map { |id| localized(GameData::Type, id) },
        "typeIcons" => copy.types.first(4).map { |id| icon_row(GameData::Type, id) },
        "moves" => copy.moves.first(8).compact.map { |move|
          { "id" => text(move.id, 64), "name" => text(move.name, 80),
            "pp" => move.pp.to_i, "maxPp" => move.total_pp.to_i,
            "typeIcon" => icon_row(GameData::Type, read(move, :type)) }
        }
      }
    end

    def self.sample(selection = ["home", 0, 0])
      scene = scene_name
      player = loaded_player(scene)
      session_for(player)
      state = {
        "scene" => scene,
        "capabilities" => player ? ["view_party"] : [],
        "party" => player ? player.party.first(6).compact.map { |pokemon| member(pokemon) } : []
      }
      look = defined?(PauseMenu) ? PauseMenu.look : nil
      state["look"] = look if look
      if player && defined?(Exploration) && defined?(ExplorationCommands)
        section, pocket, page, filter = selection
        ready = scene == "overworld" && !!ExplorationCommands.ready?
        state["explorationReady"] = ready
        # Inicio shows the map around the player and the trainer box; Más lists the pause menu.
        state["map"] = Exploration.map if (section == "map" || section == "home") && scene != "battle"
        if (section == "home" || section == "more") && scene != "battle" && defined?(PauseMenu)
          state["menu"] = PauseMenu.state(player)
        end
        state["trainer"] = Menus.trainer if section == "home" && scene != "battle" && defined?(Menus)
        if scene != "battle" && defined?(Menus)
          state["summary"] = Menus.summary(pocket) if section == "summary"
          state["card"] = Menus.card if section == "card"
          state["challenge"] = Menus.challenge if section == "rules"
          # The Pokédex: pocket 0 is the choice of Pokédex, otherwise it is the
          # Pokédex shown plus two (1 for the National one, -1); page is the
          # first row of the list asked for or, for an entry, its row, sent
          # with the rows around it.
          if section == "dex" || section == "dexentry"
            state["dexMenu"] = Menus.dex_menu
            if pocket > 0
              entry = section == "dexentry"
              state["dex"] = Menus.dex_page(pocket - 2, entry ? [page - Menus::DEX_PAGE / 2, 0].max : page, filter)
              state["dexEntry"] = Menus.dex_entry(pocket - 2, page, filter) if entry
            end
          end
        end
        if section == "bag" && scene != "battle"
          state["bag"] = Exploration.bag(pocket, page)
          state["bag"]["items"].each do |item|
            item["usable"] = ExplorationCommands.item_available?(item["id"])
          end if state["bag"]
        end
        if ready
          state["capabilities"] << "open_bag"
          state["capabilities"] << "open_map" if state["map"] && state["map"]["mapUnlocked"]
          state["capabilities"] << "reorder_party" if state["party"].length > 1
          state["capabilities"] << "use_item" if state["bag"]
          state["capabilities"] << "pause_menu" if state["menu"]
          state["capabilities"] << "fly" if state["map"] && !Array(state["map"]["fly"]).empty?
        end
      end
      state["battle"] = BattleAdapter.snapshot if player && scene == "battle" && defined?(BattleAdapter)
      state
    end

    def self.publish(state, force)
      return if !force && state == @accepted_state && !@pending_state
      if force || state != @pending_state
        @revision = (@revision || 0) + 1
        @pending_state = state
        envelope = { "protocolVersion" => 1, "sessionId" => @session_id, "revision" => @revision }.merge(state)
        @pending_json = json(envelope)
        if @pending_json.bytesize > MAX_BYTES
          @pending_state = { "scene" => "unknown", "capabilities" => [], "party" => [] }
          @pending_json = json({ "protocolVersion" => 1, "sessionId" => @session_id,
                                 "revision" => @revision }.merge(@pending_state))
          warn_once("snapshot_size", "Oversize")
        end
      end
      if Android.bridge("indigo.party.snapshot", @pending_json).to_s == "ok"
        @accepted_state = @pending_state
        @accepted_revision = @revision
        @pending_state = nil
        @pending_json = nil
        @metrics[:sent] += 1 if @metrics
      end
    end

    def self.warn_once(key, kind)
      @warnings ||= {}
      return if @warnings[key] == kind
      @warnings[key] = kind
      # No names, identifiers, paths, or snapshot contents enter logs.
      System.puts("INDIGO_PARTY #{key}=#{kind}") if defined?(System) && System.respond_to?(:puts)
    rescue StandardError
    end

    def self.configure_metrics(active, mode, now)
      if !active
        @metrics = nil
      elsif !@metrics || @metrics[:mode] != mode
        @metrics = { started: now, mode: mode, ticks: 0, polls: 0, sample: 0.0,
                     publish: 0.0, max: 0.0, sent: 0, durations: [] }
      end
    end

    def self.record_metrics(started)
      return unless @metrics
      finished = clock
      elapsed_us = (finished - started) * 1_000_000
      @metrics[:ticks] += 1
      @metrics[:max] = [@metrics[:max], elapsed_us].max
      @metrics[:durations] << elapsed_us
      @metrics[:durations].shift if @metrics[:durations].length > METRICS_SAMPLES
      return if finished - @metrics[:started] < METRICS_INTERVAL
      ordered = @metrics[:durations].sort
      median = ordered[ordered.length / 2] || 0
      p95 = ordered[[(ordered.length * 0.95).ceil - 1, 0].max] || 0
      report = "polls=#{@metrics[:polls]} sampleUs=#{@metrics[:sample].round} " \
               "publishUs=#{@metrics[:publish].round} maxUs=#{@metrics[:max].round} sent=#{@metrics[:sent]} " \
               "medianUs=#{median.round} p95Us=#{p95.round} mode=#{@metrics[:mode]} " \
               "ticks=#{@metrics[:ticks]} elapsedMs=#{((finished - @metrics[:started]) * 1000).round}"
      Android.bridge("indigo.party.metrics", report)
      mode = @metrics[:mode]
      @metrics = nil
      configure_metrics(true, mode, clock)
    rescue StandardError => error
      warn_once("metrics_error", error.class.name)
    end

    def self.read_command
      if @command && @accepted_state && !@accepted_state["explorationReady"]
        finish_command(@command[0], "busy")
        @command = nil
      end
      if @battle_command && !battle_command_matches?(@battle_command, @accepted_state && @accepted_state["battle"])
        finish_command(@battle_command[0], "stale")
        @battle_command = nil
      end
      return if @command || @battle_command || @executing_command || !defined?(ExplorationCommands)
      wire = Android.bridge("indigo.explore.take", "").to_s
      return if wire.empty? || wire.bytesize > 1024
      id, session, revision, action, *arguments = wire.split("|", -1)
      return unless id && id.match?(/\A[1-9][0-9]{0,18}\z/)
      unless session == @session_id && revision == @accepted_revision.to_s
        finish_command(id, "stale")
        return
      end
      if %w[battle_choose battle_cancel].include?(action)
        expected = action == "battle_choose" ? 5 : 4
        unless arguments.length == expected && arguments.all? { |str| str.match?(/\A[A-Za-z0-9._-]{1,128}\z/) }
          finish_command(id, "invalid")
          return
        end
        entry = [id, session, revision, action, arguments]
        if battle_command_matches?(entry, @accepted_state && @accepted_state["battle"])
          @battle_command = entry
        else
          finish_command(id, "stale")
        end
        return
      end
      unless @accepted_state && @accepted_state["explorationReady"]
        finish_command(id, "busy")
        return
      end
      args = command_arguments(action, arguments)
      unless args
        finish_command(id, "invalid")
        return
      end
      unless @accepted_state["capabilities"].include?(action)
        finish_command(id, "unavailable")
        return
      end
      if action == "pause_menu" &&
         !(defined?(PauseMenu) && PauseMenu.choices(@accepted_state["menu"]).include?(args["entry"]))
        finish_command(id, "unavailable")
        return
      end
      if action == "fly" && !Array(@accepted_state["map"] && @accepted_state["map"]["fly"]).any? { |point|
        point["id"] == args["point"]
      }
        finish_command(id, "unavailable")
        return
      end
      if action == "use_item" && !@accepted_state["bag"]["items"].any? { |item|
        item["id"] == args["itemId"] && item["usable"]
      }
        finish_command(id, "unavailable")
        return
      end
      @command = [id, session, revision, action, args]
    end

    def self.command_arguments(action, arguments)
      return nil unless arguments.all? { |str| str.match?(/\A[A-Za-z0-9._-]{1,128}\z/) }
      case action
      when "open_map"
        arguments.empty? ? {} : nil
      when "open_bag"
        # Optionally the pocket the panel shows, so the game's Bag opens on it.
        if arguments.empty? then {}
        elsif arguments.length == 1 && arguments[0].match?(/\A[1-9][0-9]?\z/) then { "pocket" => arguments[0].to_i }
        end
      when "reorder_party"
        { "memberIds" => arguments } if arguments.length.between?(2, 6)
      when "use_item"
        { "itemId" => arguments[0], "memberId" => arguments[1] } if arguments.length.between?(1, 2)
      when "pause_menu"
        { "entry" => arguments[0] } if arguments.length == 1
      when "fly"
        # The Town Map point to fly to, as the map section lists it.
        { "point" => arguments[0].to_i } if arguments.length == 1 && arguments[0].match?(/\A[0-9]{1,4}\z/)
      end
    end

    def self.finish_command(id, code)
      Android.bridge("indigo.explore.result", "#{id}|#{code}").to_s
    end

    def self.battle_command_matches?(entry, context)
      return false unless context && context["decisionId"]
      _id, session, revision, action, arguments = entry
      return false unless session == @session_id && revision == @accepted_revision.to_s
      battle_id, decision_id, turn, actor_index, token = arguments
      return false unless battle_id == context["battleId"] && decision_id == context["decisionId"] &&
                          turn == context["turn"].to_s && actor_index == context["actorIndex"].to_s
      return context["canCancel"] == true if action == "battle_cancel"
      context["options"].any? { |option| option["token"] == token && option["enabled"] == true }
    end

    # Called only by a supported original battle selector, after its frame
    # update. The original handler consumes the confirm/cancel edge.
    def self.battle_choice_pending?
      !@battle_command.nil?
    end

    def self.battle_companion_visible?
      @battle_companion_visible == true
    end

    # The panel is open on a screen of its own, so it can stand in for the pause menu.
    def self.companion_on_second_screen?
      @battle_companion_visible == true
    end

    def self.take_battle_choice(context)
      return nil unless @battle_command
      entry = @battle_command
      @battle_command = nil
      id, _session, _revision, action, arguments = entry
      unless battle_command_matches?(entry, context)
        finish_command(id, "stale")
        return nil
      end
      return nil unless finish_command(id, "started") == "ok"
      [id, action == "battle_cancel" ? "cancel" : arguments.last]
    end

    # Called by the outer Scene_Map update. Graphics.update can also be called
    # inside dialogue, battles and modal menus, so it only receives commands.
    def self.drain_command
      return if @executing_command || !@command
      id, session, revision, action, args = @command
      @command = nil
      @executing_command = true
      begin
        return finish_command(id, "busy") unless ExplorationCommands.ready?
        player = loaded_player(scene_name)
        current = sample(@selection)
        unless player && session == @session_id && revision == @accepted_revision.to_s &&
               current == @accepted_state
          return finish_command(id, "stale")
        end
        return unless finish_command(id, "started") == "ok"
        code = ExplorationCommands.execute(action, args, player)
        code = "error" unless %w[ok busy stale invalid unavailable no_effect opened].include?(code)
        finish_command(id, code)
      rescue StandardError => error
        warn_once("command_error", error.class.name)
        finish_command(id, "error")
      ensure
        @executing_command = false
      end
    end

    def self.tick
      return if @sampling || !@bridge_supported
      started = clock
      @sampling = true
      begin
        return if @next_poll && started < @next_poll
        interval = defined?(BattleAdapter) && BattleAdapter.active? ? BATTLE_INTERVAL : INTERVAL
        @next_poll = started + interval
        gate = Android.bridge("indigo.party.enabled", "").to_s
        match = /\A[12]:[0-9]+:(home|more|team|map|bag|battle|summary|card|dex|dexentry|rules):([0-9]{1,2}):([0-9]{1,4}):([01])(?::(f[a-z0-9]{1,8}))?\z/.match(gate)
        visible = !match.nil?
        @battle_companion_visible = visible && match[4] == "1"
        mode = visible ? 1 : 0
        probing = gate.start_with?("2:") || gate == "2" || gate == "-2"
        configure_metrics(probing, mode, started)
        @metrics[:polls] += 1 if @metrics
        unless visible
          @last_gate = nil
          @pending_state = nil
          @pending_json = nil
          @command = nil
          @battle_command = nil
          return
        end
        force = gate != @last_gate
        @selection = [match[1], match[2].to_i, match[3].to_i, match[5]]
        sample_started = clock
        state = sample(@selection)
        # Comparing the plain snapshot is the fingerprint; no engine object is
        # serialized, transferred to another thread, or retained as UI state.
        unchanged = state == @accepted_state && !@pending_state
        @metrics[:sample] += (clock - sample_started) * 1_000_000 if @metrics
        if force || !unchanged
          publish_started = clock
          publish(state, force)
          @metrics[:publish] += (clock - publish_started) * 1_000_000 if @metrics
        end
        @last_gate = gate
        read_command
      rescue StandardError => error
        warn_once("sample_error", error.class.name)
        @next_poll = started + 1.0
      ensure
        @sampling = false
        record_metrics(started)
      end
    end

    module GraphicsHook
      def update(*arguments, &block)
        if defined?(BattleAdapter) && BattleAdapter.respond_to?(:refresh_upper_visuals)
          BattleAdapter.refresh_upper_visuals
        end
        result = super
        IndigoAndroid::PartyAdapter.tick
        IndigoAndroid::PartyAdapter.report_fps
        result
      end
    end

    # The side menu's FPS counter shows what the game reports once a second.
    def self.report_fps
      return unless @bridge_supported
      now = clock
      return if @next_fps && now < @next_fps
      @next_fps = now + 1.0
      return unless Graphics.respond_to?(:average_frame_rate)
      Android.bridge("fps", Graphics.average_frame_rate.round.to_s)
    rescue StandardError
      @next_fps = clock + 10.0
    end

    def self.install!
      @startup_trace.disable if @startup_trace
      return unless defined?(Graphics)
      @bridge_supported = defined?(Android) && Android.respond_to?(:bridge)
      unless Graphics.singleton_class.ancestors.include?(GraphicsHook)
        Graphics.singleton_class.prepend(GraphicsHook)
      end
      ExplorationCommands.install! if defined?(ExplorationCommands)
      PauseMenu.install! if defined?(PauseMenu)
      BattleAdapter.install! if defined?(BattleAdapter)
      Widescreen.install! if defined?(Widescreen)
    end

    def self.arm!
      if defined?(Pokemon) && defined?(PluginManager) && defined?($scene) && $scene
        install!
      else
        # The imported scripts alias Graphics.update repeatedly. Installing
        # after all plugins finish prevents aliases capturing the new prepend.
        @startup_trace = TracePoint.new(:return) do |event|
          if event.method_id == :runPlugins && defined?(PluginManager) && event.self.equal?(PluginManager)
            install!
          end
        end
        @startup_trace.enable
      end
    end
  end
end

IndigoAndroid::PartyAdapter.arm!
