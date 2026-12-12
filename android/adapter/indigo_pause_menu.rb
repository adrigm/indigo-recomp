# SPDX-License-Identifier: GPL-3.0-only
# Original adapter for the user's imported game. No game code or assets.
# Shows Añil's pause menu on the bottom-screen panel: B on the map opens the
# panel's Inicio tab instead of drawing the menu on top, and each entry or
# shortcut runs the same game functions as the original menu does.
module IndigoAndroid
  module PauseMenu
    ENTRIES = %w[pokedex party bag card save options title].freeze
    SHORTCUTS = %w[rider vial radar repel].freeze
    # The question Añil asks before Salir, in Spanish, and the English edition's.
    TITLE_QUESTION = ["¿Estás segur@ de que quieres volver a la pantalla de título?",
                      "Are you sure you want to quit to the title screen?"].freeze

    def self.read(object, method, fallback = nil)
      object && object.respond_to?(method) ? object.public_send(method) : fallback
    end

    def self.has_item?(item)
      defined?($bag) && $bag && $bag.has?(item)
    rescue StandardError
      false
    end

    # ------------------------------------------------------------ B on the map

    # True when the panel took the request; the original menu is skipped then.
    def self.redirect?
      return false unless defined?(PartyAdapter) && PartyAdapter.respond_to?(:companion_on_second_screen?)
      return false unless PartyAdapter.companion_on_second_screen?
      return false unless defined?(Android) && Android.respond_to?(:bridge)
      Android.bridge("indigo.menu.request", "").to_s == "ok"
    rescue StandardError
      false
    end

    module MapMenuHook
      def call_menu(*arguments, &block)
        if IndigoAndroid::PauseMenu.redirect?
          $game_temp.menu_calling = false
          # The sound the original menu makes when it opens.
          pbSEPlay("Voltorb Flip point") if respond_to?(:pbSEPlay, true)
          return
        end
        super
      end
    end

    # ------------------------------------------------------- what the panel shows

    def self.state(player)
      entries = []
      # The names the English edition's menu gives them, when it runs in English.
      entries << choice("pokedex", "Pokédex") if read(player, :has_pokedex, false)
      entries << choice("party", "Pokémon") if read(player, :party, []).length > 0
      entries << choice("bag", Lang.t("Bolsa", "Bag"))
      entries << choice("card", PartyAdapter.text(read(player, :name, ""), 32) || Lang.t("Tarjeta", "Trainer Card"))
      entries << choice("save", Lang.t("Guardar", "Save"))
      entries << choice("options", Lang.t("Opciones", "Options"))
      entries << choice("title", Lang.t("Salir", "Exit"))
      shortcuts = []
      shortcuts << choice("rider", Lang.t("Volar", "Fly")) if rider?
      if has_item?(:VIAL) || has_item?(:EMPTYVIAL)
        charges, maximum = vial_charges
        shortcuts << choice("vial", "Vial (#{charges}/#{maximum})", charges > 0)
      end
      shortcuts << choice("radar", "Radar") if radar?
      if has_item?(:INFREPEL) || has_item?(:INFREPELOFF)
        shortcuts << choice("repel", Lang.t("Rep. Inf.", "Inf. Rep."), !!read($PokemonGlobal, :infRepel, false))
      end
      { "entries" => entries, "shortcuts" => shortcuts, "levelCap" => level_cap, "lives" => lives,
        "challenge" => defined?(Menus) && Menus.respond_to?(:challenge_active?) ? Menus.challenge_active? : false,
        "night" => night?, "gender" => read(player, :gender, 0).to_i == 1 ? 1 : 0 }
    end

    SKIN_NAME = /\A[A-Za-z0-9 _.'()+-]{1,64}\z/.freeze

    # The player's menu frame and sound volume from the game's options, so
    # the companion draws its windows and plays its sounds the same way.
    def self.look
      system = defined?($PokemonSystem) ? $PokemonSystem : nil
      return nil unless system
      look = {}
      if defined?(Settings::MENU_WINDOWSKINS)
        name = Settings::MENU_WINDOWSKINS[read(system, :frame, 0).to_i]
        look["menuSkin"] = name.to_s if name && name.to_s.match?(SKIN_NAME)
      end
      volume = read(system, :sevolume)
      look["seVolume"] = volume.to_i.clamp(0, 100) if volume.is_a?(Numeric)
      # The panel and the app follow the language the player picked in the game.
      look["language"] = Lang.code
      look
    rescue StandardError
      nil
    end

    def self.choice(id, text, on = nil)
      entry = { "id" => id, "label" => text.to_s }
      entry["on"] = on unless on.nil?
      entry
    end

    def self.choices(menu)
      return [] unless menu.is_a?(Hash)
      (menu["entries"] + menu["shortcuts"]).map { |entry| entry["id"] }
    end

    def self.rider?
      has_item?(:POKERIDER) && defined?(ADD_POKERIDER_SHORTCUT_IN_MENU) && ADD_POKERIDER_SHORTCUT_IN_MENU
    end

    def self.radar?
      return false unless has_item?(:RADAR)
      return true unless defined?(RandomizedChallenge)
      !RandomizedChallenge.enabled? || RandomizedChallenge.consistent_wild_encounters?
    rescue StandardError
      false
    end

    # The menu treats missing charges as 1; read them the same way without writing.
    def self.vial_charges
      charges = read($PokemonGlobal, :vial_charges) || 1
      maximum = read($PokemonGlobal, :max_vial_charges) || 1
      [charges.to_i, maximum.to_i]
    end

    def self.level_cap
      return nil unless defined?(LevelCapsEX) && LevelCapsEX.respond_to?(:level_cap)
      value = quietly { LevelCapsEX.level_cap }.to_i
      value.between?(1, 1000) ? value : nil
    rescue StandardError
      nil
    end

    def self.lives
      return nil unless defined?(ChallengeModes) && ChallengeModes.respond_to?(:on?)
      return nil unless ChallengeModes.on?(:MODOVIDAS)
      value = read($PokemonGlobal, :challenge_lives)
      value.is_a?(Integer) && value.between?(0, 999) ? value : nil
    rescue StandardError
      nil
    end

    def self.night?
      defined?(PBDayNight) && PBDayNight.respond_to?(:isNight?) ? !!PBDayNight.isNight? : false
    rescue StandardError
      false
    end

    # The level cap is computed by a function that also stores it in a game
    # variable, which asks the map to refresh. Reading it every few frames
    # must not refresh the map when the stored value stays the same.
    def self.quietly
      map = defined?($game_map) ? $game_map : nil
      refresh = map ? map.need_refresh : nil
      data = defined?($game_variables) && $game_variables ? $game_variables.instance_variable_get(:@data) : nil
      before = data.respond_to?(:dup) ? data.dup : nil
      result = yield
      map.need_refresh = refresh if map && !refresh && before && data == before
      result
    end

    # ---------------------------------------------------------------- commands

    # Returns "opened" when the original menu would stay open afterwards, so the
    # panel takes the controller back, and "ok" or "no_effect" when it closes.
    def self.run(entry, player)
      return "invalid" unless (ENTRIES + SHORTCUTS).include?(entry)
      return "unavailable" unless choices(state(player)).include?(entry)
      case entry
      when "pokedex" then pokedex(player)
      when "party" then party(player)
      when "bag" then bag
      when "card" then trainer_card
      when "save" then save
      when "options" then options
      when "title" then title
      when "rider" then rider
      when "vial" then vial
      when "radar" then radar
      when "repel" then repel
      end
    end

    # What the original call_menu does around the menu, without drawing it.
    def self.in_pause_menu(&block)
      ExplorationCommands.with_menu do
        $game_map.update if defined?($game_map) && $game_map
        block.call
      end
    end

    def self.pokedex(player)
      dexes = player.pokedex.accessible_dexes
      in_pause_menu do
        if dexes.length == 1
          $PokemonGlobal.pokedexDex = dexes[0]
          pbFadeOutIn { PokemonPokedexScreen.new(PokemonPokedex_Scene.new).pbStartScreen }
        else
          pbFadeOutIn { PokemonPokedexMenuScreen.new(PokemonPokedexMenu_Scene.new).pbStartScreen }
        end
      end
      "opened"
    end

    def self.party(player)
      move = nil
      in_pause_menu do
        pbFadeOutIn(99999) do
          move = PokemonPartyScreen.new(PokemonParty_Scene.new, player.party).pbPokemonScreen
        end
      end
      return "opened" unless move
      # A field move chosen from the party closes the menu and runs on the map.
      pbUseHiddenMove(move[0], move[1])
      "ok"
    end

    def self.bag
      item = nil
      in_pause_menu do
        pbFadeOutIn { item = PokemonBagScreen.new(PokemonBag_Scene.new, $bag).pbStartScreen }
      end
      return "opened" unless item
      pbUseKeyItemInField(item)
      "ok"
    end

    def self.trainer_card
      in_pause_menu do
        pbFadeOutIn { PokemonTrainerCardScreen.new(PokemonTrainerCard_Scene.new).pbStartScreen }
      end
      "opened"
    end

    def self.save
      saved = false
      in_pause_menu { saved = PokemonSaveScreen.new(PokemonSave_Scene.new).pbSaveScreen }
      saved ? "ok" : "opened"
    end

    def self.options
      in_pause_menu do
        pbFadeOutIn(99999) do
          PokemonOptionScreen.new(PokemonOption_Scene.new).pbStartScreen
          pbUpdateSceneMap
        end
      end
      pbRefreshSceneMap if defined?(FollowingPkmn) && respond_to?(:pbRefreshSceneMap, true)
      "opened"
    end

    # Salir goes back to the title screen, offering to save first, all of it
    # while the menu counts as open, as in the original.
    def self.title
      left = false
      in_pause_menu do
        next unless pbConfirmMessage(Lang.game_t(*TITLE_QUESTION))
        PokemonSaveScreen.new(PokemonSave_Scene.new).pbSaveScreen(true)
        pbFadeOutIn(99999) do
          $scene.dispose
          SaveData.mark_values_as_unloaded
          pbBGMFade(1.0)
          pbBGSFade(1.0)
          $scene = pbCallTitle
        end
        left = true
      end
      left ? "ok" : "opened"
    end

    # The original opens the fly map before checking whether the player may
    # fly, and leaves the destination set when the flight is refused. Checking
    # first shows the same message without that leftover.
    def self.rider
      return "no_effect" unless pb_can_fly_pokerider?(true)
      result = "opened"
      in_pause_menu do
        if pokerider
          result = pokerider_fly ? "ok" : "no_effect"
          $game_temp.fly_destination = nil unless result == "ok"
        end
      end
      result
    end

    def self.vial
      in_pause_menu { use_pokevial }
      "opened"
    end

    def self.radar
      in_pause_menu { pbStartRadar }
      "opened"
    end

    def self.repel
      in_pause_menu { pbToggleInfiniteRepel }
      "opened"
    end

    # ------------------------------------------------- L2 and R2 run, as in PokeDaisy

    # The panel keeps L2 and R2 for itself and answers whether one is held.
    # The game asks once per frame at most, only while the player could run.
    module RunKey
      def self.held?
        return false unless defined?(Android) && Android.respond_to?(:bridge)
        frame = defined?(Graphics) && Graphics.respond_to?(:frame_count) ? Graphics.frame_count : nil
        return @held if frame && @frame == frame
        @frame = frame
        @held = Android.bridge("indigo.run.held", "").to_s == "1"
      rescue StandardError
        @held = false
      end

      def self.forcing?
        @forcing
      end

      # Inside the block the game reads its run button (ACTION) as pressed,
      # so every rule of its own can_run? still applies.
      def self.force
        @forcing = true
        yield
      ensure
        @forcing = false
      end
    end

    module RunInput
      def press?(button)
        return true if RunKey.forcing? && button == Input::ACTION
        super
      end
    end

    module PlayerRun
      def can_run?
        return super unless RunKey.held?
        RunKey.force { super }
      end
    end

    def self.install!
      return unless defined?(Scene_Map)
      Scene_Map.prepend(MapMenuHook) unless Scene_Map.ancestors.include?(MapMenuHook)
      if defined?(Game_Player) && defined?(Input::ACTION) && Game_Player.method_defined?(:can_run?)
        Game_Player.prepend(PlayerRun) unless Game_Player.ancestors.include?(PlayerRun)
        Input.singleton_class.prepend(RunInput) unless Input.singleton_class.ancestors.include?(RunInput)
      end
    end
  end
end
