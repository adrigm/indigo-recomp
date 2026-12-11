# SPDX-License-Identifier: GPL-3.0-only
# Original panel adapter: read-only data for the companion's own menu screens
# (the Pokémon summary, the trainer card and the Pokédex). No game source or
# assets are included here. Called only on the Ruby game thread, from
# PartyAdapter.sample. Nothing here writes to the save.
module IndigoAndroid
  module Menus
    # The summary's six statistics, in the order of the game's stat arrays.
    STATS = %i[HP ATTACK DEFENSE SPECIAL_ATTACK SPECIAL_DEFENSE SPEED].freeze
    PICTURE = /\.(?:png|bmp|gif|jpe?g)\z/i

    def self.read(object, method, fallback = nil, *arguments)
      object && object.respond_to?(method) ? object.public_send(method, *arguments) : fallback
    rescue StandardError
      fallback
    end

    def self.text(value, limit = 96)
      PartyAdapter.text(value, limit)
    end

    def self.number(value)
      value.is_a?(Numeric) ? value.to_i : 0
    end

    def self.type_row(id)
      PartyAdapter.icon_row(GameData::Type, id)
    end

    # A picture path the game resolved, kept only when it is a plain file under Graphics/.
    def self.picture(path)
      path = path.to_s.tr("\\", "/")
      path += ".png" unless path.empty? || path.match?(PICTURE)
      return nil if path.empty? || !path.start_with?("Graphics/") || path.split("/").include?("..") ||
                    path.bytesize > 512 || path.include?("\0")
      path
    end

    def self.map_name(id)
      return nil unless id.is_a?(Integer) && id > 0
      name = defined?(pbGetMapNameFromId) ? pbGetMapNameFromId(id) : nil
      name.nil? || name.to_s.empty? ? nil : text(name)
    rescue StandardError
      nil
    end

    def self.date(time)
      return nil unless time.is_a?(Time)
      text(defined?(pbGetDateDisplay) ? pbGetDateDisplay(time) : time.strftime("%d/%m/%y"), 32)
    rescue StandardError
      text(time.strftime("%d/%m/%y"), 32)
    end

    # The Pokémon in party slot +slot+, with everything the game's summary
    # screen shows, read from a copy so that memoizing getters change nothing.
    def self.summary(slot)
      party = defined?($player) && $player ? PartyAdapter.read($player, :party, []) : []
      pokemon = party.is_a?(Array) ? party[slot] : nil
      return nil unless pokemon
      copy = pokemon.dup
      egg = !!read(copy, :egg?, false)
      data = {
        "slot" => slot, "id" => PartyAdapter.member_id(pokemon), "egg" => egg,
        "name" => text(read(copy, :name, "")), "ball" => ball(copy), "sprite" => sprite(copy, egg),
        "memo" => memo(copy, egg)
      }
      return data.merge("eggSteps" => number(read(copy, :steps_to_hatch, 0))) if egg
      data.merge(about(copy)).merge(stats(copy)).merge("moves" => moves(copy), "weak" => weaknesses(copy))
    rescue StandardError => error
      PartyAdapter.warn_once("summary_error", error.class.name)
      nil
    end

    def self.ball(copy)
      item = GameData::Item.try_get(read(copy, :poke_ball))
      item ? text(item.id, 64) : nil
    rescue StandardError
      nil
    end

    def self.sprite(copy, egg)
      species = read(copy, :species)
      form = read(copy, :form_simple, 0)
      path = if egg
               read(GameData::Species, :egg_sprite_filename, nil, species, form)
             else
               read(GameData::Species, :front_sprite_filename, nil, species, form, read(copy, :gender, 0),
                    !!read(copy, :shiny?, false), !!read(copy, :shadowPokemon?, false))
             end
      path ? picture(path) : nil
    end

    def self.about(copy)
      status = read(copy, :status)
      owner = read(copy, :owner)
      item = read(copy, :item)
      level = number(read(copy, :level, 1))
      growth = read(copy, :growth_rate)
      max_level = defined?(GameData::GrowthRate) ? GameData::GrowthRate.max_level : 100
      exp = number(read(copy, :exp, 0))
      shadow = !!read(copy, :shadowPokemon?, false)
      {
        "species" => text(read(copy, :speciesName, "")), "level" => level,
        "gender" => number(read(copy, :gender, 2)).clamp(0, 2), "shiny" => !!read(copy, :shiny?, false),
        "superShiny" => !!read(copy, :super_shiny?, false),
        "statusIcon" => PartyAdapter.status_icon(copy, status && status != :NONE ? status : nil),
        "pokerusCured" => number(read(copy, :pokerusStage, 0)) == 2,
        "types" => Array(read(copy, :types, [])).first(2).map { |type| type_row(type) },
        "markings" => Array(read(copy, :markings, [])).first(6).map { |mark| number(mark).clamp(0, 2) },
        "shinyLeaf" => number(read(copy, :shiny_leaf, 0)).clamp(0, 6),
        "owner" => owner ? text(read(owner, :name, ""), 64) : "",
        "ownerGender" => owner ? number(read(owner, :gender, 2)) : 2,
        "ownerId" => owner ? number(read(owner, :public_id, 0)) & 0xFFFF : 0,
        "exp" => exp,
        "nextExp" => growth && level < max_level ? [growth.minimum_exp_for_level(level + 1) - exp, 0].max : -1,
        "expFraction" => (read(copy, :exp_fraction, 0.0).to_f * 1000).round.clamp(0, 1000),
        "item" => item ? text(item.name, 64) : nil, "itemId" => item ? text(item.id, 64) : nil,
        "itemText" => item ? text(item.description, 400) : nil,
        "happiness" => number(read(copy, :happiness, 0)).clamp(0, 255),
        "shadow" => shadow, "hideNature" => shadow && number(read(copy, :heartStage, 0)) > 3
      }
    end

    def self.memo(copy, egg)
      method = number(read(copy, :obtain_method, 0))
      met = map_name(read(copy, :obtain_map))
      met ||= read(copy, :obtain_text).to_s.empty? ? nil : text(read(copy, :obtain_text))
      nature = read(copy, :nature)
      {
        "metMap" => met, "metMethod" => method, "metLevel" => number(read(copy, :obtain_level, 0)),
        "metDate" => date(read(copy, :timeReceived)),
        "hatchMap" => map_name(read(copy, :hatched_map)), "hatchDate" => date(read(copy, :timeEggHatched)),
        "nature" => egg || nature.nil? ? nil : text(nature.name, 32),
        "characteristic" => egg ? nil : characteristic(copy)
      }
    end

    # The order the summary screen walks the IVs in for the characteristic.
    CHARACTERISTIC_ORDER = %i[HP ATTACK DEFENSE SPEED SPECIAL_ATTACK SPECIAL_DEFENSE].freeze

    # The characteristic line under the nature on the summary's notes: the
    # statistic with the highest IV, walking from personalID % 6 and keeping
    # the first on a tie, and its phrase for that IV % 5. The phrases are the
    # summary plugin's own, read once from the game's plugin scripts and
    # translated as the game translates them; without them there is no line.
    def self.characteristic(copy)
      phrases = characteristic_phrases
      return nil unless phrases
      ivs = read(copy, :iv, {}) || {}
      start = number(read(copy, :personalID, 0)) % 6
      best = CHARACTERISTIC_ORDER[start]
      6.times do |step|
        stat = CHARACTERISTIC_ORDER[(start + step) % 6]
        best = stat if number(ivs[stat]) > number(ivs[best])
      end
      line = phrases[best] && phrases[best][number(ivs[best]) % 5]
      line ? text(line) : nil
    rescue StandardError
      nil
    end

    def self.characteristic_phrases
      return @characteristic_phrases unless @characteristic_phrases.nil?
      @characteristic_phrases = false
      source = summary_plugin_source
      start = source ? source.index(/characteristics\s*=\s*\{/) : nil
      return false unless start
      block = source[start, 6000]
      table = {}
      block.scan(/(?::([A-Z_]+)\s*=>|\b([A-Z_]+):)\s*\[(.*?)\]/m) do |symbol, label, list|
        texts = list.scan(/_INTL\("((?:[^"\\]|\\.)*)"\)/).flatten.map { |phrase| phrase.gsub(/\\(.)/, "\\1") }
        next unless texts.length == 5
        table[(symbol || label).to_sym] = texts.map { |phrase| defined?(_INTL) ? _INTL(phrase) : phrase }
        break if table.length == 6
      end
      @characteristic_phrases = CHARACTERISTIC_ORDER.all? { |stat| table[stat] } ? table : false
    rescue StandardError
      @characteristic_phrases = false
    end

    # The summary plugin's script, from the game's compiled plugins.
    def self.summary_plugin_source
      return nil unless defined?(load_data) || respond_to?(:load_data, true)
      plugins = load_data("Data/PluginScripts.rxdata")
      return nil unless plugins.is_a?(Array)
      plugins.each do |plugin|
        next unless plugin.is_a?(Array) && plugin[0].to_s.include?("Summary")
        Array(plugin[2]).each do |script|
          code = Zlib::Inflate.inflate(script[1]).force_encoding(Encoding::UTF_8)
          return code if code.include?("characteristics") && code.include?("drawPageTwo")
        end
      end
      nil
    rescue StandardError
      nil
    end

    def self.stats(copy)
      values = [read(copy, :totalhp, 0), read(copy, :attack, 0), read(copy, :defense, 0),
                read(copy, :spatk, 0), read(copy, :spdef, 0), read(copy, :speed, 0)].map { |value| number(value) }
      base = read(copy, :baseStats, {}) || {}
      iv = read(copy, :iv, {}) || {}
      ev = read(copy, :ev, {}) || {}
      up = down = -1
      nature = read(copy, :nature_for_stats)
      Array(read(nature, :stat_changes, [])).each do |stat, change|
        index = STATS.index(stat)
        next unless index
        up = index if change.to_i > 0
        down = index if change.to_i < 0
      end
      ability = read(copy, :ability)
      hidden = defined?(pbHiddenPower) ? (pbHiddenPower(copy) rescue nil) : nil
      {
        "hp" => number(read(copy, :hp, 0)), "stats" => values,
        "base" => STATS.map { |stat| number(base[stat]) }, "iv" => STATS.map { |stat| number(iv[stat]) },
        "ev" => STATS.map { |stat| number(ev[stat]) }, "natureUp" => up, "natureDown" => down,
        "ability" => ability ? text(ability.name, 64) : nil,
        "abilityText" => ability ? text(ability.description, 400) : nil,
        "hiddenPower" => hidden.is_a?(Array) ? type_row(hidden[0]) : nil
      }
    end

    # The attacking types that hit the Pokémon's own types twice or four times
    # as hard, by the game's own type chart: [{"type" => row, "times" => 2|4}].
    # Abilities and held items are not counted; nothing is shown without a chart.
    def self.weaknesses(copy)
      return [] unless defined?(Effectiveness) && Effectiveness.respond_to?(:calculate) && defined?(GameData::Type)
      types = Array(read(copy, :types, [])).compact.first(2)
      return [] if types.empty?
      normal = if Effectiveness.const_defined?(:NORMAL_EFFECTIVE_MULTIPLIER)
                 Effectiveness::NORMAL_EFFECTIVE_MULTIPLIER
               elsif Effectiveness.const_defined?(:NORMAL_EFFECTIVE)
                 Effectiveness::NORMAL_EFFECTIVE
               else
                 1.0
               end
      result = []
      GameData::Type.each do |type|
        next if read(type, :pseudo_type, false)
        ratio = Effectiveness.calculate(type.id, *types).to_f / normal.to_f
        times = ratio >= 4 ? 4 : ratio >= 2 ? 2 : nil
        row = type_row(type.id)
        result << { "type" => row, "times" => times } if times && row
      end
      result.sort_by { |entry| -entry["times"] }.first(18)
    rescue StandardError
      []
    end

    def self.moves(copy)
      Array(read(copy, :moves, [])).first(4).compact.map do |move|
        power = read(move, :display_damage, nil, copy) || read(move, :display_power, nil, copy) ||
                read(move, :power, 0)
        accuracy = read(move, :display_accuracy, nil, copy) || read(move, :accuracy, 0)
        {
          "name" => text(read(move, :name, ""), 64), "type" => type_row(read(move, :display_type, nil, copy) ||
            read(move, :type)),
          "category" => number(read(move, :display_category, nil, copy) || read(move, :category, 2)).clamp(0, 2),
          "power" => number(power), "accuracy" => number(accuracy),
          "pp" => number(read(move, :pp, 0)), "maxPp" => number(read(move, :total_pp, 0)),
          "text" => text(read(move, :description, ""), 400)
        }
      end
    end

    # ------------------------------------------------------------ trainer card

    # The game variable the card shows as PUNTOS.
    POINTS_VARIABLE = 234

    # What the trainer card shows, front and back. Values the game has not set
    # yet (no start date, no Hall of Fame entry) stay nil: the card's own
    # screen fills some of them in when it opens, and this one never writes.
    def self.card
      player = defined?($player) ? $player : nil
      return nil unless player
      badges = Array(read(player, :badges, [])).first(8).map { |badge| !!badge }
      badges += [false] * (8 - badges.size)
      money = number(read(player, :money, 0))
      start = read($PokemonGlobal, :startTime)
      {
        "name" => text(read(player, :name, ""), 32),
        "id" => number(read(player, :public_ID, 0)) & 0xFFFF,
        "money" => text(read(money, :to_s_formatted, money.to_s), 32),
        "points" => number(variable(POINTS_VARIABLE)),
        "badgeCount" => number(read(player, :badge_count, badges.count(true))),
        "badges" => badges,
        "seconds" => play_seconds,
        "start" => start.is_a?(Time) ? start_text(start) : nil,
        "sprite" => trainer_sprite(player),
        "stars" => number(read(player, :stars, 0)).clamp(0, 99),
        "fullName" => text(read(player, :fullname2, nil) || read(player, :full_name, nil) ||
          read(player, :name, ""), 64),
        "fame" => fame(read(player, :halloffame, nil)),
        "online" => online(read(player, :online_stats, nil))
      }
    rescue StandardError => error
      PartyAdapter.warn_once("card_error", error.class.name)
      nil
    end

    # What Inicio's trainer box and the panel's status bar show: money, play
    # time, badges and the Pokédex counts (none before the player has one).
    def self.trainer
      player = defined?($player) ? $player : nil
      return nil unless player
      badges = Array(read(player, :badges, [])).first(8).map { |badge| !!badge }
      badges += [false] * (8 - badges.size)
      money = number(read(player, :money, 0))
      dex = pokedex
      {
        "money" => text(read(money, :to_s_formatted, money.to_s), 32),
        "seconds" => play_seconds,
        "badgeCount" => number(read(player, :badge_count, badges.count(true))),
        "badges" => badges,
        "seen" => dex ? number(read(dex, :seen_count, 0, -1)) : nil,
        "owned" => dex ? number(read(dex, :owned_count, 0, -1)) : nil
      }
    rescue StandardError => error
      PartyAdapter.warn_once("trainer_error", error.class.name)
      nil
    end

    def self.variable(index)
      defined?($game_variables) && $game_variables ? $game_variables[index] : nil
    rescue StandardError
      nil
    end

    # The card counts frames as the game's own card does (frame_count over
    # frame_rate), which differs from $stats.play_time; the latter is only a
    # fallback for a runtime without a frame counter.
    def self.play_seconds
      seconds = nil
      if defined?(Graphics) && Graphics.respond_to?(:frame_count)
        seconds = Graphics.frame_count / [Graphics.frame_rate.to_i, 1].max
      end
      seconds = read(defined?($stats) ? $stats : nil, :play_time) unless seconds.is_a?(Numeric)
      [number(seconds), 0].max
    rescue StandardError
      0
    end

    # The first Hall of Fame entry, [time, seconds played], as the card's back
    # shows it; nil before the player enters it.
    def self.fame(entry)
      return nil unless entry.is_a?(Array) && entry[0].is_a?(Time)
      minutes = [number(entry[1]), 0].max / 60
      { "date" => start_text(entry[0]), "time" => format("%02d:%02d", minutes / 60, minutes % 60) }
    rescue StandardError
      nil
    end

    # Online battles won and lost and trades, as the cable club plugin keeps them.
    def self.online(stats)
      value = lambda do |key|
        found = stats.is_a?(Hash) ? (stats[key] || stats[key.to_s]) : read(stats, key, 0)
        [number(found), 0].max
      end
      { "wins" => value.call(:battles_wins), "losses" => value.call(:battles_lost),
        "trades" => value.call(:trade_count) }
    rescue StandardError
      { "wins" => 0, "losses" => 0, "trades" => 0 }
    end

    def self.start_text(time)
      month = defined?(pbGetAbbrevMonthName) ? pbGetAbbrevMonthName(time.mon) : time.mon.to_s
      text("#{month} #{time.day}, #{time.year}", 32)
    rescue StandardError
      nil
    end

    def self.trainer_sprite(player)
      type = read(player, :trainer_type)
      return nil unless type && defined?(GameData::TrainerType)
      path = read(GameData::TrainerType, :player_front_sprite_filename, nil, type)
      path ? picture(path) : nil
    end

    # ------------------------------------------------------------------ Pokédex

    DEX_PAGE = 40

    def self.pokedex
      player = defined?($player) ? $player : nil
      dex = player ? read(player, :pokedex) : nil
      dex && read(player, :has_pokedex, false) ? dex : nil
    end

    # The Pokédexes the game's own Pokédex menu offers, with their counts.
    # -1 is the National Pokédex.
    def self.dex_menu
      dex = pokedex
      return nil unless dex
      Array(read(dex, :accessible_dexes, [])).first(16).map do |index|
        total = defined?(pbGetRegionalDexLength) ? (pbGetRegionalDexLength(index) rescue 0) : 0
        { "dex" => index, "name" => dex_name(dex, index), "total" => number(total),
          "seen" => number(read(dex, :seen_count, 0, index)), "owned" => number(read(dex, :owned_count, 0, index)) }
      end
    end

    def self.dex_name(dex, index)
      names = defined?(Settings) && Settings.respond_to?(:pokedex_names) ? Settings.pokedex_names : nil
      position = index < 0 ? number(read(dex, :dexes_count, 1)) - 1 : index
      name = names.is_a?(Array) ? names[position] : nil
      name = name[0] if name.is_a?(Array)
      name.nil? || name.to_s.empty? ? "Pokédex" : text(name, 64)
    rescue StandardError
      "Pokédex"
    end

    def self.accessible?(dex, index)
      Array(read(dex, :accessible_dexes, [])).include?(index)
    end

    # The species of Pokédex +index+ as the game's list orders them, each with
    # its number, trimmed of unseen species at the end as the game's list is.
    # Cached until the player sees another species.
    def self.dex_species(dex, index)
      seen_total = number(read(dex, :seen_count, 0, -1))
      @dex_cache ||= {}
      cached = @dex_cache[index]
      return cached[1] if cached && cached[0] == seen_total
      list = index >= 0 && defined?(pbAllRegionalSpecies) ? pbAllRegionalSpecies(index) : nil
      if !list.is_a?(Array) || list.empty?
        list = []
        GameData::Species.each_species { |species| list << species.id }
      end
      shift = defined?(Settings::DEXES_WITH_OFFSETS) && Settings::DEXES_WITH_OFFSETS.include?(index)
      rows = []
      list.each_with_index { |species, i| rows << [species, shift ? i : i + 1] if species }
      rows.shift if shift && rows.first && !seen?(dex, rows.first[0])
      rows.pop while !rows.empty? && !seen?(dex, rows.last[0])
      @dex_cache[index] = [seen_total, rows]
      rows
    end

    def self.seen?(dex, species)
      !!read(dex, :seen?, false, species)
    end

    # A filter on a Pokédex's list, as the panel asks for it: "f", then which
    # species (a all, o caught, u not caught, n not seen); then maybe "t" and
    # a type's icon row, for caught species of that type (the game's own
    # search knows the types of caught species only); and "l" and an initial,
    # for seen species whose name starts with it.
    FILTER = /\Af([aoun])(?:t([0-9]{1,2}))?(?:l([a-z]))?\z/

    def self.filter_of(filter)
      match = FILTER.match(filter.to_s)
      return nil if !match || (match[1] == "a" && !match[2] && !match[3])
      { status: match[1], type: match[2] && match[2].to_i, letter: match[3] }
    end

    # A name's first letter, plain: accents taken off, as a search by initial reads it.
    def self.initial(name)
      name.to_s.strip[0].to_s.tr("ÁÀÄÂÉÈËÊÍÌÏÎÓÒÖÔÚÙÜÛáàäâéèëêíìïîóòöôúùüû",
                                 "AAAAEEEEIIIIOOOOUUUUaaaaeeeeiiiioooouuuu").downcase
    end

    # The rows of Pokédex +index+'s list that the filter lets through, in order.
    def self.dex_rows(dex, index, filter)
      rows = dex_species(dex, index)
      wanted = filter_of(filter)
      return rows unless wanted
      key = [index, filter, number(read(dex, :seen_count, 0, -1)), number(read(dex, :owned_count, 0, -1)), rows.size]
      return @filtered[1] if @filtered && @filtered[0] == key
      result = rows.select do |species, _shown|
        seen = seen?(dex, species)
        owned = seen && owned?(dex, species)
        next false if wanted[:status] == "o" && !owned
        next false if wanted[:status] == "u" && owned
        next false if wanted[:status] == "n" && seen
        if wanted[:type] || wanted[:letter]
          next false unless wanted[:type] ? owned : seen
          _gender, form = dex_look(dex, species)
          data = GameData::Species.get_species_form(species, form)
          next false if wanted[:type] && Array(read(data, :types, [])).none? { |type| type_row(type) == wanted[:type] }
          next false if wanted[:letter] && initial(read(data, :name, "")) != wanted[:letter]
        end
        true
      end
      @filtered = [key, result]
      result
    end

    # The types a Pokédex's list can be filtered by: their icon rows and names.
    def self.dex_types
      return @dex_types if @dex_types
      types = []
      GameData::Type.each do |type|
        next if read(type, :pseudo_type, false)
        row = type_row(read(type, :id))
        types << { "row" => row, "name" => text(read(type, :name, ""), 32) } if row && types.none? { |t| t["row"] == row }
      end
      @dex_types = types.first(32)
    rescue StandardError
      []
    end

    def self.owned?(dex, species)
      !!read(dex, :owned?, false, species)
    end

    # The form and gender the Pokédex shows for +species+, as the game's list picks them.
    def self.dex_look(dex, species)
      gender, form, _shiny = read(dex, :last_form_seen, [0, 0, false], species)
      [number(gender), number(form)]
    end

    def self.dex_sprite(species, gender, form)
      path = read(GameData::Species, :front_sprite_filename, nil, species, form, gender, false, false)
      path ? picture(path) : nil
    end

    # Up to DEX_PAGE rows of Pokédex +index+'s list from row +start+. Unseen
    # species give only their number.
    def self.dex_page(index, start, filter = nil)
      dex = pokedex
      return nil unless dex && accessible?(dex, index)
      filter = nil unless filter_of(filter)
      rows = dex_rows(dex, index, filter)
      start = start.clamp(0, [rows.size - 1, 0].max)
      items = (rows[start, DEX_PAGE] || []).map do |species, shown|
        row = { "number" => shown, "seen" => seen?(dex, species), "owned" => owned?(dex, species) }
        if row["seen"]
          gender, form = dex_look(dex, species)
          data = GameData::Species.get_species_form(species, form)
          row["name"] = text(read(data, :name, ""), 64)
          row["sprite"] = dex_sprite(species, gender, form)
        end
        row
      end
      { "dex" => index, "name" => dex_name(dex, index), "start" => start, "count" => rows.size,
        "seen" => number(read(dex, :seen_count, 0, index)), "owned" => number(read(dex, :owned_count, 0, index)),
        "rows" => items, "filter" => filter || "fa", "types" => dex_types }
    rescue StandardError => error
      PartyAdapter.warn_once("dex_error", error.class.name)
      nil
    end

    # The Pokédex entry of row +position+ in Pokédex +index+: nothing for an
    # unseen species, and only its name and picture for one seen but not caught.
    def self.dex_entry(index, position, filter = nil)
      dex = pokedex
      return nil unless dex && accessible?(dex, index)
      filter = nil unless filter_of(filter)
      species, shown = dex_rows(dex, index, filter)[position]
      return nil unless species && seen?(dex, species)
      gender, form = dex_look(dex, species)
      data = GameData::Species.get_species_form(species, form)
      owned = owned?(dex, species)
      entry = { "dex" => index, "position" => position, "number" => shown, "name" => text(read(data, :name, ""), 64),
                "sprite" => dex_sprite(species, gender, form), "owned" => owned, "filter" => filter || "fa" }
      # Its area page, as the game's Pokédex offers it for any species seen.
      areas = defined?(Exploration) ? Exploration.species_areas(species) : nil
      entry["areas"] = areas if areas
      return entry unless owned
      footprint = read(GameData::Species, :footprint_filename, nil, species, form)
      entry.merge(
        "category" => text(read(data, :category, ""), 64),
        "height" => number(read(data, :height, 0)), "weight" => number(read(data, :weight, 0)),
        "text" => text(read(data, :pokedex_entry, ""), 600),
        "types" => Array(read(data, :types, [])).uniq.first(2).map { |type| type_row(type) },
        "footprint" => footprint ? picture(footprint) : nil
      )
    rescue StandardError => error
      PartyAdapter.warn_once("dex_error", error.class.name)
      nil
    end

    # ---------------------------------------------------------------- challenge

    # Whether a Nuzlocke challenge is running, or chosen and waiting for the first Poké Ball.
    def self.challenge_active?
      return false unless defined?(ChallengeModes)
      running = ChallengeModes.respond_to?(:on?) && ChallengeModes.on?
      queued = ChallengeModes.respond_to?(:queued?) && ChallengeModes.queued?
      !!(running || queued)
    rescue StandardError
      false
    end

    # The challenge's rules as the rulebook lists them, in the game's order and
    # with the game's own descriptions, and its counters. Like the rulebook, it
    # leaves out the whiteout rule and shows the lives rule's text only when
    # resurrections are on.
    def self.challenge
      return { "active" => false, "rules" => [] } unless challenge_active?
      table = ChallengeModes.const_defined?(:RULES) ? ChallengeModes::RULES : {}
      revives = number(read($PokemonGlobal, :sacred_ash_count, 0))
      lives = read($PokemonGlobal, :challenge_lives)
      rules = ChallengeModes.respond_to?(:rules) ? Array(ChallengeModes.rules).first(32) : []
      rows = rules.filter_map do |rule|
        next if rule == :GAME_OVER_WHITEOUT
        entry = table.is_a?(Hash) ? table[rule] : nil
        next unless entry.is_a?(Hash)
        description = rule == :MODOVIDAS && revives <= 0 ? nil : entry[:desc]
        description = _INTL(description) if description.is_a?(String) && defined?(_INTL)
        { "id" => text(rule.to_s, 32), "text" => description.is_a?(String) ? text(description, 400) : nil }
      end
      {
        "active" => true, "rules" => rows,
        "lives" => rules.include?(:MODOVIDAS) && lives.is_a?(Integer) && lives >= 0 ? lives : nil,
        "revives" => rules.include?(:MODOASISTIDO) ? [revives, 0].max : 0,
        "maxParty" => number(read($PokemonGlobal, :max_party_size, 6)).clamp(0, 6),
        "started" => !!(ChallengeModes.respond_to?(:on?) && ChallengeModes.on?)
      }
    rescue StandardError => error
      PartyAdapter.warn_once("challenge_error", error.class.name)
      nil
    end
  end
end
