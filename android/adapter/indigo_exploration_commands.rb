# SPDX-License-Identifier: GPL-3.0-only
# Original command adapter for the user's imported game. No game code/assets.
# Commands enter only after a normal Scene_Map update, on the Ruby game thread.
module IndigoAndroid
  module ExplorationCommands
    ACTIONS = %w[open_map open_bag reorder_party use_item pause_menu fly].freeze

    def self.read(object, method, fallback = nil)
      object && object.respond_to?(method) ? object.public_send(method) : fallback
    end

    def self.ready?
      return false if @executing || !defined?(Scene_Map) || !defined?($scene) || !$scene.is_a?(Scene_Map)
      return false unless defined?($player) && $player && read($player, :party).is_a?(Array)
      return false unless defined?($game_temp) && $game_temp && defined?($game_system) && $game_system
      return false unless defined?($game_player) && $game_player
      return false if read($game_system, :menu_disabled, false)
      %i[in_battle in_menu in_storage in_mini_update message_window_showing
         player_transferring transition_processing title_screen_calling
         interact_calling menu_calling ready_menu_calling battle_calling].each do |flag|
        return false if read($game_temp, flag, false)
      end
      return false if read($game_temp, :fadestate, 0).to_i > 0
      return false if read($game_player, :moving?, false) || read($game_player, :jumping?, false)
      return false if read($game_player, :move_route_forcing, false)
      return false if defined?($PokemonGlobal) && read($PokemonGlobal, :forced_movement?, false)
      return false if defined?(pbMapInterpreterRunning?) && pbMapInterpreterRunning?
      if defined?(SaveData) && SaveData.instance_variable_defined?(:@values)
        value = SaveData.instance_variable_get(:@values).find { |entry| read(entry, :id) == :player }
        return false if value && !value.loaded?
      end
      true
    rescue StandardError
      false
    end

    def self.delegates_ui?(action, _arguments = nil)
      ACTIONS.include?(action)
    end

    # Matches the original Bag's availability of "Use". This is not an effect
    # prediction: ownership, target validity and current phase are checked later.
    def self.item_available?(id)
      return false unless defined?(GameData::Item) && defined?(ItemHandlers)
      return false unless (id.is_a?(String) || id.is_a?(Symbol)) && id.to_s.bytesize.between?(1, 128)
      item = GameData::Item.try_get(id)
      return false unless item
      ItemHandlers.hasOutHandler(item.id) ||
        (item.is_machine? && defined?($player) && $player && read($player, :party, []).length > 0)
    rescue StandardError
      false
    end

    def self.map_unlocked?(player)
      read(player, :has_pokegear, false) ||
        (defined?($bag) && $bag && $bag.has?(:TOWNMAP))
    end

    def self.member_id(pokemon)
      return nil unless defined?(PartyAdapter) && PartyAdapter.respond_to?(:member_id)
      PartyAdapter.member_id(pokemon)
    end

    def self.resolve_member(player, id)
      return nil unless id.is_a?(String) && id.bytesize.between?(1, 128)
      matches = player.party.select { |pokemon| pokemon && member_id(pokemon) == id }
      matches.length == 1 ? matches.first : nil
    end

    def self.with_menu
      temporary = $game_temp
      previous = temporary.in_menu
      temporary.in_menu = true
      $game_player.straighten if $game_player.respond_to?(:straighten)
      yield
    ensure
      temporary.in_menu = previous if temporary
      Input.update if defined?(Input) && Input.respond_to?(:update)
    end

    def self.with_party_screen(player, help)
      screen = nil
      pbFadeOutIn do
        scene = PokemonParty_Scene.new
        screen = PokemonPartyScreen.new(scene, player.party)
        begin
          screen.pbStartScene(help, false)
          yield screen
        ensure
          screen.pbEndScene if screen
        end
      end
    end

    def self.open_bag(arguments = {})
      return "unavailable" unless defined?($bag) && $bag && defined?(PokemonBagScreen) && defined?(PokemonBag_Scene)
      pocket = arguments["pocket"]
      if pocket.is_a?(Integer) && pocket >= 1 && $bag.respond_to?(:last_viewed_pocket=) &&
         (!defined?(PokemonBag) || !PokemonBag.respond_to?(:pocket_count) || pocket <= PokemonBag.pocket_count)
        $bag.last_viewed_pocket = pocket
      end
      selected = nil
      with_menu do
        pbFadeOutIn do
          screen = PokemonBagScreen.new(PokemonBag_Scene.new, $bag)
          selected = screen.pbStartScreen
        end
      end
      # The original Bag returns an item only when its original field handler
      # needs the map restored. That handler performs its own game checks.
      pbUseKeyItemInField(selected) if selected
      "opened"
    end

    def self.open_map(player)
      return "unavailable" unless map_unlocked?(player)
      return "unavailable" unless defined?(PokemonRegionMap_Scene) && defined?(PokemonRegionMapScreen)
      destination = nil
      with_menu do
        pbFadeOutIn do
          scene = PokemonRegionMap_Scene.new(-1, false)
          destination = PokemonRegionMapScreen.new(scene).pbStartScreen
        end
      end
      if destination
        $game_temp.fly_destination = destination
        pbFlyToNewLocation
      end
      "opened"
    end

    # Flies with the Pokérider to a point the panel's map offered, as the
    # Pokérider's own fly screen does once a destination is chosen.
    def self.fly(arguments)
      return "invalid" unless arguments.keys == ["point"] && arguments["point"].is_a?(Integer)
      return "unavailable" unless defined?(Exploration) && respond_to?(:pokerider_fly, true)
      map = Exploration.map
      destination = map ? Exploration.fly_destination(map["regionId"], arguments["point"]) : nil
      return "unavailable" unless destination
      result = "no_effect"
      flight = lambda do
        $game_temp.fly_destination = destination
        result = pokerider_fly ? "ok" : "no_effect"
        $game_temp.fly_destination = nil unless result == "ok"
      end
      if defined?(PauseMenu) && PauseMenu.respond_to?(:in_pause_menu)
        PauseMenu.in_pause_menu(&flight)
      else
        with_menu(&flight)
      end
      result
    end

    def self.reorder_party(arguments, player)
      return "invalid" unless arguments.keys == ["memberIds"]
      desired = arguments["memberIds"]
      return "invalid" unless desired.is_a?(Array) && desired.length.between?(2, 6)
      return "invalid" unless desired.all? { |id| id.is_a?(String) && id.bytesize.between?(1, 128) }
      return "unavailable" unless defined?(PokemonParty_Scene) && defined?(PokemonPartyScreen)
      current = player.party.map { |pokemon| pokemon && member_id(pokemon) }
      return "invalid" unless desired.length == current.length && desired.uniq.length == desired.length
      return "invalid" unless current.all? { |id| id.is_a?(String) } && desired.sort == current.sort
      return "no_effect" if desired == current
      # The party screen's own swap, on a scene that draws nothing: what
      # plugins add to the swap still runs, and nothing fades on the map.
      screen = PokemonPartyScreen.new(SilentPartyScene.new, player.party)
      desired.each_with_index do |id, destination|
        # Re-resolve against the current array after each native swap.
        source = player.party.index { |pokemon| pokemon && member_id(pokemon) == id }
        raise ArgumentError, "Party changed during native reorder" if source.nil?
        screen.pbSwitch(destination, source) if source != destination
      end
      # Closing the party screen refreshes the following Pokémon; so does this.
      FollowingPkmn.refresh(false) if defined?(FollowingPkmn) && FollowingPkmn.respond_to?(:refresh)
      player.party.map { |pokemon| member_id(pokemon) } == desired ? "ok" : "no_effect"
    end

    # The party scene's swap hooks only animate; here they do nothing.
    class SilentPartyScene
      def pbSwitchBegin(*); end

      def pbSwitchEnd(*); end

      def pbRefresh(*); end

      def pbRefreshSingle(*); end

      def pbHardRefresh(*); end

      def update(*); end
    end

    def self.use_item(arguments, player)
      return "invalid" unless (arguments.keys - %w[itemId memberId]).empty?
      id = arguments["itemId"]
      return "invalid" unless id.is_a?(String) && id.bytesize.between?(1, 128)
      return "unavailable" unless defined?($bag) && $bag && item_available?(id)
      item = GameData::Item.try_get(id)
      before = $bag.quantity(item.id).to_i
      return "unavailable" unless before > 0
      target_id = arguments["memberId"]
      target = target_id.nil? ? nil : resolve_member(player, target_id)
      return "invalid" if !target_id.nil? && !target
      result = 0
      if target
        # Machines and Pokémon-use items use the game's existing validations,
        # quantity picker, messages, effects, and consumption in a real scene.
        return "unavailable" unless defined?(pbCanUseOnPokemon?) && pbCanUseOnPokemon?(item.id)
        return "unavailable" unless defined?(PokemonParty_Scene) && defined?(PokemonPartyScreen)
        with_menu do
          with_party_screen(player, Lang.game_t("Usar un objeto en el equipo", "Use an item on the party")) do |screen|
            if resolve_member(player, target_id).equal?(target) && pbCheckUseOnPokemon(item.id, target, screen)
              result = pbUseItemOnPokemon(item.id, target, screen) ? 1 : 0
            end
          end
        end
      else
        with_menu { result = pbUseItem($bag, item.id) }
        result = pbUseKeyItemInField(item.id) ? 1 : 0 if result == 2
      end
      # The native Bag picker can return cancellation after one successful use.
      # A consumed item still counts as used in that case.
      result == 1 || $bag.quantity(item.id).to_i < before ? "ok" : "no_effect"
    end

    def self.execute(action, arguments, player)
      entered = false
      return "invalid" unless ACTIONS.include?(action) && arguments.is_a?(Hash)
      return "invalid" unless arguments.keys.all? { |key| key.is_a?(String) }
      return "busy" unless @inside_frame && @game_thread.equal?(Thread.current) && !$scene.nil? && $scene.equal?(@frame_scene)
      return "busy" unless ready?
      return "invalid" unless player && player.equal?($player)
      return "invalid" if action == "open_map" && !arguments.empty?
      return "invalid" if action == "open_bag" && !(arguments.keys - ["pocket"]).empty?
      @executing = true
      entered = true
      case action
      when "open_map" then open_map(player)
      when "open_bag" then open_bag(arguments)
      when "reorder_party" then reorder_party(arguments, player)
      when "use_item" then use_item(arguments, player)
      when "fly" then fly(arguments)
      when "pause_menu"
        return "invalid" unless arguments.keys == ["entry"] && defined?(PauseMenu)
        PauseMenu.run(arguments["entry"], player)
      end
    rescue StandardError => error
      warn_error(error)
      "unavailable"
    ensure
      @executing = false if entered
    end

    def self.after_map_update(scene)
      return if @executing || @draining || !defined?($scene) || !$scene.equal?(scene)
      return unless defined?(PartyAdapter) && PartyAdapter.respond_to?(:drain_command)
      return unless @game_thread.equal?(Thread.current)
      @draining = true
      @inside_frame = true
      @frame_scene = scene
      begin
        PartyAdapter.drain_command
      rescue StandardError => error
        warn_error(error)
      ensure
        @inside_frame = false
        @frame_scene = nil
        @draining = false
      end
    end

    def self.warn_error(error)
      return if @last_error == error.class.name
      @last_error = error.class.name
      System.puts("INDIGO_EXPLORATION_COMMAND error=#{error.class.name}") if defined?(System) && System.respond_to?(:puts)
    rescue StandardError
    end

    module MapUpdateHook
      def update(*arguments, &block)
        @indigo_exploration_depth = (@indigo_exploration_depth || 0) + 1
        result = super
        IndigoAndroid::ExplorationCommands.after_map_update(self) if @indigo_exploration_depth == 1
        result
      ensure
        @indigo_exploration_depth -= 1
      end
    end

    def self.install!
      @startup_trace.disable if @startup_trace
      return unless defined?(Scene_Map)
      @game_thread = Thread.current
      Scene_Map.prepend(MapUpdateHook) unless Scene_Map.ancestors.include?(MapUpdateHook)
    end

    def self.arm!
      if defined?(Scene_Map) && defined?(PluginManager) && defined?($scene) && $scene
        install!
      else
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

IndigoAndroid::ExplorationCommands.arm!
