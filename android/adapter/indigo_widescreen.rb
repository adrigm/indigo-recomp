# SPDX-License-Identifier: GPL-3.0-only
# Original adapter for the user's imported game. No game code or assets.
# A wider map on a 16:9 screen, as PokeDaisy does: the map shows more tiles
# to the left and right, never stretched, while menus, battles, cutscenes
# with pictures and the title keep the game's 4:3 screen they were drawn for.
module IndigoAndroid
  module Widescreen
    NARROW = 512
    HEIGHT = 384
    # 16:9 at the game's height, even so the 4:3 part sits exactly in the middle.
    WIDE = 684
    SIDE = (WIDE - NARROW) / 2
    # Frames between looks at the setting, and at the map's pictures.
    SETTING_EVERY = 60
    PICTURES_EVERY = 4

    # ------------------------------------------------------------ the setting

    # Ajustes › "Mapa arriba": on unless the player turned it off. The app
    # answers at once, so turning it off or on takes effect on the map.
    def self.wanted?
      frame = Graphics.frame_count
      return @wanted if !@wanted.nil? && @wanted_at && (frame - @wanted_at).abs < SETTING_EVERY
      @wanted_at = frame
      @wanted = !(defined?(Android) && Android.respond_to?(:bridge)) ||
                Android.bridge("indigo.widescreen", "").to_s != "0"
    rescue StandardError
      @wanted = false
    end

    # --------------------------------------------------- when the map is wide

    # Screens drawn for 4:3 open on top of the map, nested or not.
    def self.narrow_depth
      @narrow_depth ||= 0
    end

    def self.push_narrow
      @narrow_depth = narrow_depth + 1
      sync!
    end

    def self.pop_narrow
      @narrow_depth = [narrow_depth - 1, 0].max
      sync!
    end

    def self.while_narrow
      push_narrow
      yield
    ensure
      pop_narrow
    end

    # Pictures were placed for 4:3, and a cutscene can cover the screen with one.
    def self.pictures_shown?
      screen = defined?($game_screen) ? $game_screen : nil
      pictures = screen && screen.respond_to?(:pictures) ? screen.pictures : nil
      return false unless pictures
      (1...pictures.length).any? { |i| (name = pictures[i] && pictures[i].name) && !name.empty? }
    rescue StandardError
      false
    end

    def self.map_shown?
      defined?($scene) && defined?(Scene_Map) && $scene.is_a?(Scene_Map) && narrow_depth.zero?
    end

    # A battle is 4:3 from the first frame of its intro, whose trainer
    # pictures were drawn for it, through what follows it (an evolution) until
    # the screen is black. The intro's fade layer is made before that first
    # frame, at the wide size, so the map fades back in wide over all of it.
    def self.battle_animation
      outer = @in_animation
      @in_animation = true
      @battle_coming = true unless @battle
      yield
    ensure
      @in_animation = outer
      battle_end
    end

    def self.after_battle(block)
      block ? block.call : nil
    ensure
      battle_end
    end

    def self.battle_scene_over
      battle_end unless @in_animation
    end

    def self.battle_begin
      @battle_coming = false
      return if @battle
      @battle = true
      push_narrow
    end

    def self.battle_end
      @battle_coming = false
      return unless @battle
      @battle = false
      pop_narrow
    end

    def self.width_wanted
      map_shown? && wanted? && !pictures_shown? ? WIDE : NARROW
    end

    def self.sync!
      switch(width_wanted)
    end

    # ----------------------------------------------------------- the switch

    def self.switch(width)
      before = Graphics.width
      return if before == width || ![NARROW, WIDE].include?(before)
      Graphics.resize_screen(width, HEIGHT)
      # The engine fits a new size to the window only when the window itself
      # resizes, which never happens on Android: setting this redoes the fit.
      Graphics.fixed_aspect_ratio = true if Graphics.respond_to?(:fixed_aspect_ratio=)
      center_player(width)
      move_camera(before, width)
      fit_viewports
    end

    def self.center_for(width)
      ((width / 2) - (Game_Map::TILE_WIDTH / 2)) * Game_Map::X_SUBPIXELS
    end

    # The camera keeps the player in the middle of whichever width is shown.
    def self.center_player(width)
      value = center_for(width)
      return if Game_Player.const_defined?(:SCREEN_CENTER_X, false) && Game_Player::SCREEN_CENTER_X == value
      Game_Player.send(:remove_const, :SCREEN_CENTER_X) if Game_Player.const_defined?(:SCREEN_CENTER_X, false)
      Game_Player.const_set(:SCREEN_CENTER_X, value)
    end

    # Where the map's own rules put the camera when it follows the player.
    def self.follow_x(map, player, width)
      value = player.real_x - center_for(width)
      metadata = map.respond_to?(:metadata) ? map.metadata : nil
      if metadata && metadata.respond_to?(:snap_edges) && metadata.snap_edges
        limit = (map.width - (width.to_f / Game_Map::TILE_WIDTH)) * Game_Map::REAL_RES_X
        value = [0, [value, limit].min].max
      end
      value
    end

    # A camera that follows the player keeps following it; one an event moved
    # keeps the same middle.
    def self.move_camera(before, after)
      map = defined?($game_map) ? $game_map : nil
      player = defined?($game_player) ? $game_player : nil
      return unless map && player
      if (map.display_x - follow_x(map, player, before)).abs < 1
        map.display_x = follow_x(map, player, after)
      else
        map.display_x += (before - after) / 2 * Game_Map::X_SUBPIXELS
      end
    rescue StandardError
      nil
    end

    # Viewports the map scripts make once, at the 4:3 size.
    def self.fit_viewports
      if defined?(Spriteset_Map)
        %i[@@viewport0 @@viewport3].each do |name|
          next unless Spriteset_Map.class_variable_defined?(name)
          Spriteset_Map.class_variable_get(name).rect.set(0, 0, Graphics.width, HEIGHT)
        end
      end
      if defined?(Spriteset_Global) && Spriteset_Global.class_variable_defined?(:@@viewport2)
        offset = Graphics.width == WIDE ? SIDE : 0
        Spriteset_Global.class_variable_get(:@@viewport2).rect.set(offset, 0, NARROW, HEIGHT)
      end
    end

    # ------------------------------------------------------------ the hooks

    # The map's tiles are laid out once for the screen's width: always for the
    # wide one, so the setting can change while playing.
    def self.as_wide
      @reporting_wide = true
      yield
    ensure
      @reporting_wide = false
    end

    def self.reporting_wide?
      @reporting_wide == true
    end

    def self.installed?
      @installed == true
    end

    # A text box keeps the width it opened with, so the map waits for it.
    def self.text_shown?
      defined?($game_temp) && $game_temp && $game_temp.message_window_showing
    end

    # Each frame on the map: a picture shown or the setting changed.
    def self.frame
      return unless installed?
      battle_begin if @battle_coming
      return unless defined?($scene) && $scene.is_a?(Scene_Map)
      sync! if Graphics.frame_count % PICTURES_EVERY == 0 && !text_shown?
    rescue StandardError
      nil
    end

    module ScreenWidth
      def width
        IndigoAndroid::Widescreen.reporting_wide? ? IndigoAndroid::Widescreen::WIDE : super
      end

      def update(*arguments, &block)
        result = super
        IndigoAndroid::Widescreen.frame
        result
      end
    end

    module WideTiles
      def initialize(*arguments, &block)
        IndigoAndroid::Widescreen.as_wide { super }
      end
    end

    module MapScene
      def main
        widescreen = IndigoAndroid::Widescreen
        widescreen.sync!
        # A loaded game keeps the camera it was saved with.
        $game_player.center($game_player.x, $game_player.y) if Graphics.width == widescreen::WIDE && $game_player
        super
      ensure
        IndigoAndroid::Widescreen.sync!
      end
    end

    # Menus open from the map behind a fade to black (or white): the switch
    # happens while the screen is covered.
    module FadeHook
      def pbFadeOutIn(*arguments, &block)
        super(*arguments) { IndigoAndroid::Widescreen.narrow_block(block) }
      end

      def pbFadeOutInWhite(*arguments, &block)
        super(*arguments) { IndigoAndroid::Widescreen.narrow_block(block) }
      end

      def pbFadeOutInWithUpdate(*arguments, &block)
        super(*arguments) { IndigoAndroid::Widescreen.narrow_block(block) }
      end

      def pbBattleAnimation(*arguments, &block)
        widescreen = IndigoAndroid::Widescreen
        widescreen.battle_animation do
          super(*arguments) { widescreen.after_battle(block) }
        end
      end
    end

    def self.narrow_block(block)
      value = 0
      while_narrow { value = block.call if block }
      value
    end

    FADES = %i[pbFadeOutIn pbFadeOutInWhite pbFadeOutInWithUpdate pbBattleAnimation].freeze

    module BattleScene
      def pbStartBattle(*arguments)
        IndigoAndroid::Widescreen.battle_begin
        super
      end

      def pbEndBattle(*arguments)
        super
      ensure
        IndigoAndroid::Widescreen.battle_scene_over
      end
    end

    # Screens drawn over the map without a fade, laid out for 4:3: the
    # original pause menu, shops, the key item and Hall of Fame screens, and
    # a few of the game's own. The switch happens as they open.
    OVER_THE_MAP = {
      "DP_PauseMenu" => %i[initialize],
      "PokemonMartScreen" => %i[pbBuyScreen pbSellScreen],
      "BattlePointShopScreen" => %i[pbBuyScreen],
      "Object" => %i[pbEvolutionCheck pbHallOfFameEntry pbHallOfFamePC pbStartRadar openPokedexOnPokemon
                     pbGetKeyItem pbAbrirAlbum pbSelectMoveMenu pbCableClub]
    }.freeze

    def self.narrow_over_the_map!
      OVER_THE_MAP.each do |owner_name, names|
        next unless Object.const_defined?(owner_name)
        owner = Object.const_get(owner_name)
        names = names.select { |name| owner.method_defined?(name) || owner.private_method_defined?(name) }
        next if names.empty?
        hidden = names.select { |name| owner.private_method_defined?(name) }
        owner.prepend(Module.new do
          names.each do |name|
            define_method(name) do |*arguments, **options, &block|
              IndigoAndroid::Widescreen.while_narrow { super(*arguments, **options, &block) }
            end
          end
          private(*hidden) unless hidden.empty?
        end)
      end
    end

    def self.install!
      return if installed?
      return unless defined?(Scene_Map) && defined?(Game_Player) && defined?(Game_Map)
      return unless defined?(Graphics) && Graphics.respond_to?(:resize_screen)
      Graphics.singleton_class.prepend(ScreenWidth)
      TilemapRenderer.prepend(WideTiles) if defined?(TilemapRenderer)
      Scene_Map.prepend(MapScene)
      if FADES.all? { |name| Object.private_method_defined?(name) || Object.method_defined?(name) }
        Object.prepend(FadeHook)
      end
      Battle::Scene.prepend(BattleScene) if defined?(Battle::Scene)
      narrow_over_the_map!
      @installed = true
      sync!
    rescue StandardError
      @installed = false
    end
  end
end
