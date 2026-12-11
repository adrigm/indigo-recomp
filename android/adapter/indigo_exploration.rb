# SPDX-License-Identifier: GPL-3.0-only
# Original read-only projection of the imported game's bag and regional map.
# Called by the panel adapter on the Ruby game thread; never opens game menus.
module IndigoAndroid
  module Exploration
    PAGE_SIZE = 40
    MAX_POCKETS = 16
    MAX_SLOTS = 8192
    MAX_QUANTITY = 2_147_483_647
    GRID_STEP = 16
    IMAGE_ROOT = "Graphics/UI/Town Map/".freeze

    def self.read(object, method, fallback = nil)
      object && object.respond_to?(method) ? object.public_send(method) : fallback
    end

    def self.text(value, limit = 96)
      string = value.to_s.dup
      string.force_encoding(Encoding::UTF_8) if string.encoding == Encoding::ASCII_8BIT
      string = string.encode(Encoding::UTF_8, invalid: :replace, undef: :replace)
      string = string.gsub(/[\x00-\x1f\x7f]/, " ")
      string.byteslice(0, limit).to_s.force_encoding(Encoding::UTF_8).scrub
    end

    def self.loaded?
      player = defined?($player) ? $player : nil
      return false unless player
      if defined?(PartyAdapter) && PartyAdapter.respond_to?(:loaded_player)
        return !!PartyAdapter.loaded_player(PartyAdapter.scene_name)
      end
      return false unless defined?($scene) && $scene
      return false if $scene.class.name.to_s.match?(/Scene_(?:Intro|DebugIntro)|PokemonLoad/)
      if defined?(SaveData) && SaveData.instance_variable_defined?(:@values)
        value = SaveData.instance_variable_get(:@values).find { |entry| read(entry, :id) == :player }
        return false if value && !value.loaded?
      end
      true
    end

    # Do not call PokemonBag#pockets: that accessor may rearrange the live bag.
    # Inspect owned slots only, and resolve descriptions for the requested page.
    def self.bag(pocket = 0, page = 0)
      return nil unless loaded? && defined?($bag) && $bag && defined?(GameData::Item)
      names = defined?(PokemonBag) ? PokemonBag.pocket_names : []
      names = names.is_a?(Array) ? names.first(MAX_POCKETS) : []
      pockets = names.each_with_index.map { |name, index| { "id" => index + 1, "name" => text(name) } }
      requested = pocket.is_a?(Integer) && pocket.between?(0, names.length) ? pocket : 0
      requested_page = page.is_a?(Integer) && page >= 0 ? page : 0
      stored = $bag.instance_variable_get(:@pockets)
      counts = {}
      scanned = 0
      truncated = false
      if stored.is_a?(Array)
        truncated = true if stored.length > MAX_POCKETS + 1
        stored.first(MAX_POCKETS + 1).each do |slots|
          next unless slots.is_a?(Array)
          slots.each do |slot|
            if scanned >= MAX_SLOTS
              truncated = true
              break
            end
            scanned += 1
            next unless slot.is_a?(Array) && slot.length >= 2 && slot[1].is_a?(Integer) && slot[1] > 0
            next unless slot[0].is_a?(Symbol) || slot[0].is_a?(String) || slot[0].is_a?(Integer) ||
                        slot[0].is_a?(GameData::Item)
            data = GameData::Item.try_get(slot[0])
            next unless data
            actual_pocket = read(data, :pocket)
            next unless actual_pocket.is_a?(Integer) && actual_pocket.between?(1, names.length)
            next unless requested == 0 || actual_pocket == requested
            id = text(read(data, :id), 256)
            if id.empty? || id.bytesize > 64
              truncated = true
              next
            end
            entry = counts[id] ||= [data, actual_pocket, 0]
            total = entry[2] + slot[1]
            truncated = true if total > MAX_QUANTITY
            entry[2] = [total, MAX_QUANTITY].min
          end
          break if scanned >= MAX_SLOTS
        end
      end
      page_count = [(counts.length + PAGE_SIZE - 1) / PAGE_SIZE, 1].max
      selected_page = [requested_page, page_count - 1].min
      items = counts.to_a.slice(selected_page * PAGE_SIZE, PAGE_SIZE).to_a.map do |id, entry|
        data, actual_pocket, quantity = entry
        name = text(read(data, :display_name, read(data, :name)), 96)
        { "id" => id, "name" => name.empty? ? id : name,
          "pocket" => actual_pocket, "quantity" => quantity,
          "description" => text(read(data, :description), 384),
          "showQuantity" => show_quantity?(data), "register" => register_state(data) }
      end
      { "pockets" => pockets, "pocket" => requested, "page" => selected_page,
        "pageCount" => page_count, "count" => counts.length, "items" => items, "truncated" => truncated }
    end

    # The Bag writes "x 3" for most items; key items show their register mark instead.
    def self.show_quantity?(data)
      data.respond_to?(:show_quantity?) ? !!data.show_quantity? : true
    rescue StandardError
      true
    end

    # 2: registered for the Ready Menu, 1: could be, 0: neither (the Bag's icon_register rows).
    def self.register_state(data)
      return 0 unless data.respond_to?(:is_important?) && data.is_important?
      return 2 if $bag.respond_to?(:registered?) && $bag.registered?(data.id)
      defined?(pbCanRegisterItem?) && pbCanRegisterItem?(data.id) ? 1 : 0
    rescue StandardError
      0
    end

    def self.metadata(id)
      return nil unless defined?(GameData::MapMetadata) && id.is_a?(Integer) && id > 0
      GameData::MapMetadata.try_get(id)
    end

    def self.position(metadata)
      raw = read(metadata, :town_map_position)
      return nil unless raw.is_a?(Array) && raw.length >= 3
      return nil unless raw.first(3).all? { |value| value.is_a?(Integer) && value >= 0 }
      return nil if raw[1] > 4096 || raw[2] > 4096
      raw.first(3)
    end

    def self.visited?(id)
      global = defined?($PokemonGlobal) ? $PokemonGlobal : nil
      visits = read(global, :visitedMaps)
      !!(visits.respond_to?(:[]) && visits[id])
    end

    # A missing interior position may use only the player's own recent trail.
    # There is no default to region 0 and no search through unexplored maps.
    def self.current_position(map, meta)
      raw = position(meta)
      if raw
        x, y = raw[1], raw[2]
        size = read(meta, :town_map_size)
        width, height = read(map, :width), read(map, :height)
        player = defined?($game_player) ? $game_player : nil
        tile_x, tile_y = read(player, :x), read(player, :y)
        if size.is_a?(Array) && size[0].is_a?(Integer) && size[0].between?(1, 4096) &&
           size[1].is_a?(String) && size[1].length <= 16384 &&
           width.is_a?(Integer) && width > 0 && height.is_a?(Integer) && height > 0 &&
           tile_x.is_a?(Integer) && tile_y.is_a?(Integer)
          rows = (size[1].length + size[0] - 1) / size[0]
          x += [[tile_x, 0].max, width - 1].min * size[0] / width if size[0] > 1
          y += [[tile_y, 0].max, height - 1].min * rows / height if rows > 1
        end
        return [raw[0], x, y, "metadata"]
      end
      global = defined?($PokemonGlobal) ? $PokemonGlobal : nil
      trail = read(global, :mapTrail)
      return nil unless trail.is_a?(Array)
      trail.first(16).each do |id|
        next if id == read(map, :map_id) || !visited?(id)
        previous = position(metadata(id))
        return [previous[0], previous[1], previous[2], "trail"] if previous
      end
      nil
    end

    # This getter avoids MapMetadata#name, which substitutes the player's name
    # with gsub! on a localized string in the imported version of Essentials.
    def self.area_name(map, meta)
      place_name(read(map, :map_id), meta)
    end

    def self.place_name(map_id, meta)
      name = read(meta, :real_name)
      if name && defined?(MessageTypes::MAP_NAMES) && respond_to?(:pbGetMessageFromHash, true)
        name = pbGetMessageFromHash(MessageTypes::MAP_NAMES, name)
      end
      if name.to_s.empty? && respond_to?(:pbGetBasicMapNameFromId, true)
        name = pbGetBasicMapNameFromId(map_id)
      end
      name = name.to_s.dup
      player = defined?($player) ? $player : nil
      name = name.gsub(/\\PN/, read(player, :name, "").to_s)
      if defined?($game_variables) && $game_variables
        name = name.gsub(/\\v\[(\d+)\]/i) { $game_variables[Regexp.last_match(1).to_i].to_s }
      end
      text(name, 128)
    end

    def self.map_unlocked?
      player = defined?($player) ? $player : nil
      return true if read(player, :has_pokegear, false)
      return false unless defined?($bag) && $bag && defined?(GameData::Item)
      data = GameData::Item.try_get(:TOWNMAP)
      return false unless data
      stored = $bag.instance_variable_get(:@pockets)
      return false unless stored.is_a?(Array)
      stored.first(MAX_POCKETS + 1).any? do |slots|
        slots.is_a?(Array) && slots.first(MAX_SLOTS).any? do |slot|
          slot.is_a?(Array) && slot[0] == data.id && slot[1].is_a?(Integer) && slot[1] > 0
        end
      end
    end

    def self.image_path(filename)
      return nil unless filename.is_a?(String)
      relative = filename.dup.tr("\\", "/")
      return nil if relative.empty? || relative.bytesize > 400 || relative.start_with?("/") ||
                    relative.match?(/[\x00-\x1f\x7f:]/) ||
                    relative.split("/").any? { |part| part.empty? || part == "." || part == ".." }
      extensions = File.extname(relative).empty? ? [".png", ".bmp", ".gif", ".jpg", ".jpeg"] : [""]
      extensions.each do |extension|
        path = IMAGE_ROOT + relative + extension
        next unless path.match?(/\.(?:png|bmp|gif|jpe?g)\z/i)
        return text(path, 512) if File.file?(path)
      end
      nil
    end

    def self.overlays(region_id)
      return [] unless defined?(Settings::REGION_MAP_EXTRAS) && defined?($game_switches) && $game_switches
      result = []
      Settings::REGION_MAP_EXTRAS.first(64).each do |graphic|
        next unless graphic.is_a?(Array) && graphic.length >= 5 && graphic[0] == region_id
        next unless graphic[1].is_a?(Integer) && graphic[1] > 0 && $game_switches[graphic[1]]
        next unless graphic[2].is_a?(Integer) && graphic[3].is_a?(Integer) &&
                    graphic[2].between?(0, 4096) && graphic[3].between?(0, 4096)
        path = image_path(graphic[4])
        result << { "imagePath" => path, "x" => graphic[2] * GRID_STEP, "y" => graphic[3] * GRID_STEP } if path
        break if result.length >= 32
      end
      result
    end

    def self.map
      return nil unless loaded? && defined?($game_map) && $game_map
      current = $game_map
      meta = read(current, :metadata)
      map_id = read(current, :map_id)
      location = current_position(current, meta)
      region = nil
      if location && defined?(GameData::TownMap)
        region = GameData::TownMap.try_get(location[0])
        location = nil unless region
      end
      allowed = map_unlocked?
      path = allowed && region ? image_path(read(region, :filename)) : nil
      place, details = region ? town_map_names(region, location[1], location[2]) : [nil, nil]
      {
        "area" => area_name(current, meta),
        "place" => place, "details" => details,
        "region" => region ? text(read(region, :name), 128) : nil,
        "regionId" => location ? location[0] : nil,
        "x" => location ? location[1] : nil, "y" => location ? location[2] : nil,
        # Source-image pixel centers. Grid cells start at (0,0), step (16,16).
        "iconX" => location ? location[1] * GRID_STEP + GRID_STEP / 2 : nil,
        "iconY" => location ? location[2] * GRID_STEP + GRID_STEP / 2 : nil,
        "imagePath" => path,
        "overlays" => path ? overlays(location[0]) : [],
        "visited" => map_id.is_a?(Integer) && visited?(map_id),
        "positionSource" => location ? location[3] : "unavailable",
        "outdoors" => !!read(meta, :outdoor_map, false),
        "mapUnlocked" => allowed,
        "playerIcon" => path ? player_icon : nil,
        "fly" => path ? fly_points(location[0]) : [],
        "encounters" => route_encounters || []
      }
    end

    # The places the Pokérider can fly to from here, as its fly screen offers
    # them: Town Map points with a destination, whose switch is on and whose
    # map the player has visited. Empty when the Pokérider cannot fly now.
    def self.fly_points(region_id)
      return [] unless rider_can_fly?
      result = []
      first_points(town_map_points(region_id)).each do |index, point|
        next unless fly_point?(point)
        name, details = square_names(point)
        result << { "id" => index, "x" => point[0], "y" => point[1], "name" => name, "details" => details }
        break if result.length >= 64
      end
      result
    rescue StandardError
      []
    end

    # Where point +index+ of the region's Town Map takes the player, if the Pokérider can go there now.
    def self.fly_destination(region_id, index)
      return nil unless index.is_a?(Integer) && rider_can_fly?
      point = first_points(town_map_points(region_id))[index]
      fly_point?(point) ? [point[4], point[5], point[6]] : nil
    rescue StandardError
      nil
    end

    # The fly screen and the map read only the first point listed for each
    # square: {index => point}, in the Town Map's order.
    def self.first_points(points)
      seen = {}
      result = {}
      points.each_with_index do |point, index|
        next unless point.is_a?(Array) && point[0].is_a?(Integer) && point[1].is_a?(Integer)
        next if seen[[point[0], point[1]]]
        seen[[point[0], point[1]]] = true
        result[index] = point
      end
      result
    end

    # The name and point of interest the map shows for a square's first
    # point: the name unless its switch number is not a real switch, the
    # point of interest only while its switch is on.
    def self.square_names(point)
      switch = point[7]
      name = switch && switch.to_i <= 0 ? nil : translated(:REGION_LOCATION_NAMES, point[2])
      details = switch_on?(switch) ? translated(:REGION_LOCATION_DESCRIPTIONS, point[3]) : nil
      [name, details]
    end

    def self.town_map_points(region_id)
      return [] unless region_id.is_a?(Integer) && defined?(GameData::TownMap)
      region = GameData::TownMap.try_get(region_id)
      points = read(region, :point, [])
      points.is_a?(Array) ? points.first(4096) : []
    end

    def self.fly_point?(point)
      return false unless point.is_a?(Array) && point[0].is_a?(Integer) && point[1].is_a?(Integer)
      return false unless point[4].is_a?(Integer) && point[5].is_a?(Integer) && point[6].is_a?(Integer)
      switch_on?(point[7]) && visited?(point[4])
    end

    # A Town Map point without a switch always shows; one with a switch only while it is on.
    def self.switch_on?(switch)
      return true unless switch
      !!(switch.to_i > 0 && defined?($game_switches) && $game_switches && $game_switches[switch.to_i])
    end

    # Añil's own check for the Pokérider, without its messages.
    def self.rider_can_fly?
      return false unless respond_to?(:pb_can_fly_pokerider?, true)
      !!pb_can_fly_pokerider?(false)
    rescue StandardError
      false
    end

    # The Town Map's own names for a square, as its screen writes them under the
    # map: the place and its point of interest (pbGetMapLocation, pbGetMapDetails).
    def self.town_map_names(region, x, y)
      points = read(region, :point, [])
      return [nil, nil] unless points.is_a?(Array)
      point = first_points(points.first(4096)).values.find { |entry| entry[0] == x && entry[1] == y }
      point ? square_names(point) : [nil, nil]
    rescue StandardError
      [nil, nil]
    end

    def self.translated(kind, value)
      return nil if value.nil? || value.to_s.empty?
      if defined?(MessageTypes) && MessageTypes.const_defined?(kind) && defined?(pbGetMessageFromHash)
        value = pbGetMessageFromHash(MessageTypes.const_get(kind), value)
      end
      result = text(value, 128)
      result.empty? ? nil : result
    rescue StandardError
      nil
    end

    # The player's marker on the Town Map, as the game's own map screen draws it.
    def self.player_icon
      return nil unless defined?($player) && $player && defined?(GameData::TrainerType) &&
                        GameData::TrainerType.respond_to?(:player_map_icon_filename)
      key = [read($player, :trainer_type), read($player, :outfit, 0)]
      return @player_icon[1] if @player_icon && @player_icon[0] == key
      name = GameData::TrainerType.player_map_icon_filename(key[0])
      name = name.is_a?(String) ? name.tr("\\", "/") : ""
      path = name.start_with?(IMAGE_ROOT) ? image_path(name[IMAGE_ROOT.length..]) : nil
      @player_icon = [key, path]
      path
    rescue StandardError
      nil
    end

    # ---------------------------------------------------------------- wild Pokémon
    # Where wild Pokémon live, by the game's own encounter tables, read as its
    # encounter list (the Radar) and the Pokédex's area page read them: the
    # tables of the encounter version in use, the classic ones only in
    # classic mode and the others outside it. Nothing is rolled or written.

    # Añil's switch for classic mode (MODO_CLASICO).
    def self.classic_mode?
      return false unless Object.const_defined?(:MODO_CLASICO)
      switch = Object.const_get(:MODO_CLASICO)
      !!(switch.is_a?(Integer) && defined?($game_switches) && $game_switches && $game_switches[switch])
    rescue StandardError
      false
    end

    def self.encounter_version
      global = defined?($PokemonGlobal) ? $PokemonGlobal : nil
      version = read(global, :encounter_version, 0)
      version.is_a?(Integer) ? version : 0
    end

    # {encounter type => slots} of one map's encounter data that apply now.
    def self.encounter_tables(data)
      types = read(data, :types, {})
      return {} unless types.is_a?(Hash)
      classic = classic_mode?
      types.select { |kind, slots| kind.to_s.end_with?("Classic") == classic && slots.is_a?(Array) }
    end

    # The species data a slot ([chance, species, lowest, highest]) names, or nil.
    def self.slot_species(slot)
      return nil unless slot.is_a?(Array) && defined?(GameData::Species)
      GameData::Species.try_get(slot[1])
    rescue StandardError
      nil
    end

    # How the game's encounter list names an encounter type (Hierba, Surfeando,
    # Pescando...), or the type's own name.
    def self.method_name(kind)
      names = Object.const_defined?(:USER_DEFINED_NAMES) ? Object.const_get(:USER_DEFINED_NAMES) : nil
      name = names.is_a?(Hash) ? names[kind] : nil
      if name.nil? && defined?(GameData::EncounterType)
        type = GameData::EncounterType.try_get(kind)
        name = read(type, :real_name)
      end
      text(name || kind, 48)
    rescue StandardError
      text(kind, 48)
    end

    def self.species_icon(data)
      return nil unless data && GameData::Species.respond_to?(:icon_filename)
      path = GameData::Species.icon_filename(read(data, :species), read(data, :form, 0), 0, false, false, false)
      path = path.to_s.tr("\\", "/")
      return nil if !path.start_with?("Graphics/") || path.split("/").include?("..") || path.bytesize > 512 ||
                    path.include?("\0")
      path.match?(/\.(?:png|bmp|gif|jpe?g)\z/i) ? path : nil
    rescue StandardError
      nil
    end

    def self.pokedex_counts
      player = defined?($player) ? $player : nil
      dex = read(player, :pokedex)
      [read(dex, :seen_count, 0), read(dex, :owned_count, 0)]
    rescue StandardError
      [0, 0]
    end

    def self.player_seen?(species)
      player = defined?($player) ? $player : nil
      !!(player.respond_to?(:seen?) && player.seen?(species))
    rescue StandardError
      false
    end

    def self.player_owned?(species)
      player = defined?($player) ? $player : nil
      !!(player.respond_to?(:owned?) && player.owned?(species))
    rescue StandardError
      false
    end

    # The wild Pokémon of the map the player is on, as the game's encounter
    # list shows them: by how they are met, commonest first, each species once.
    # A species not seen yet comes without its name (the list draws it as a
    # silhouette); one seen and one caught are told apart. nil off the map.
    def self.route_encounters
      return nil unless loaded? && defined?($game_map) && $game_map && defined?(GameData::Encounter)
      map_id = read($game_map, :map_id)
      return nil unless map_id.is_a?(Integer)
      version = encounter_version
      key = [map_id, version, classic_mode?, pokedex_counts]
      return @route[1] if @route && @route[0] == key
      data = GameData::Encounter.get(map_id, version)
      groups = []
      encounter_tables(data).each do |kind, slots|
        name = method_name(kind)
        group = groups.find { |entry| entry["method"] == name }
        unless group
          break if groups.length >= 8
          group = { "method" => name, "species" => [] }
          groups << group
        end
        slots.sort_by { |slot| -slot[0].to_i }.each do |slot|
          form = slot_species(slot)
          next unless form
          id = read(form, :id)
          next if group["species"].length >= 16 || group["species"].any? { |entry| entry[:id] == id }
          species = read(form, :species)
          seen = player_seen?(species)
          entry = { id: id, "seen" => seen, "owned" => seen && player_owned?(species), "icon" => species_icon(form) }
          entry["name"] = text(read(form, :name, ""), 64) if seen
          group["species"] << entry
        end
      end
      groups.each { |group| group["species"].each { |entry| entry.delete(:id) } }
      groups.reject! { |group| group["species"].empty? }
      @route = [key, groups]
      groups
    rescue StandardError
      nil
    end

    # Where +species+ lives, for the panel's Pokédex area page: every map
    # whose tables name it, as the game's area page finds them, leaving out
    # maps the game hides from the Pokédex. Places the player has not visited
    # are only counted, so the panel names no place before the game does.
    def self.species_areas(species)
      return nil unless species && defined?(GameData::Encounter)
      version = encounter_version
      visits = read(defined?($PokemonGlobal) ? $PokemonGlobal : nil, :visitedMaps)
      visited_count = visits.respond_to?(:count) ? visits.count { |value| value } : 0
      key = [species, version, classic_mode?, visited_count]
      @areas ||= {}
      return @areas[species][1] if @areas[species] && @areas[species][0] == key
      places = []
      hidden = []
      GameData::Encounter.each_of_version(version) do |data|
        kinds = encounter_tables(data).select { |_kind, slots|
          slots.any? { |slot| read(slot_species(slot), :species) == species }
        }.keys
        next if kinds.empty?
        map_id = read(data, :map)
        next unless map_id.is_a?(Integer)
        meta = metadata(map_id)
        next if meta.respond_to?(:has_flag?) && meta.has_flag?("HideEncountersInPokedex")
        name = place_name(map_id, meta)
        next if name.empty?
        unless visited?(map_id)
          hidden << name unless hidden.include?(name)
          next
        end
        place = places.find { |entry| entry["name"] == name }
        unless place
          next if places.length >= 32
          place = { "name" => name, "methods" => [] }
          places << place
        end
        kinds.each do |kind|
          method = method_name(kind)
          place["methods"] << method unless place["methods"].include?(method) || place["methods"].length >= 6
        end
      end
      hidden -= places.map { |place| place["name"] }
      result = { "places" => places, "unvisited" => hidden.length }
      @areas.shift if @areas.length >= 64
      @areas[species] = [key, result]
      result
    rescue StandardError
      nil
    end
  end
end
