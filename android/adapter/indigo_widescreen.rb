# SPDX-License-Identifier: GPL-3.0-only
# Original adapter for the user's imported game. No game code or assets.
# A wider map on a 16:9 screen, as PokeDaisy does: the map shows more tiles
# to the left and right, never stretched, while menus, battles and the title
# keep the game's 4:3 screen they were drawn for.
module IndigoAndroid
  module Widescreen
    NARROW = 512
    HEIGHT = 384
    # 16:9 at the game's height, even so the 4:3 part sits exactly in the middle.
    WIDE = 684

    def self.enabled?
      return @enabled unless @enabled.nil?
      @enabled = !defined?(Android) || !Android.respond_to?(:bridge) ||
                 Android.bridge("indigo.widescreen", "").to_s != "0"
    rescue StandardError
      @enabled = false
    end

    def self.wide?
      Graphics.width == WIDE
    end

    def self.side
      (WIDE - NARROW) / 2
    end

    # Fullscreen menus and battles, nested or not, count here.
    def self.narrow_depth
      @narrow_depth ||= 0
    end

    def self.map_shown?
      defined?($scene) && $scene.is_a?(Scene_Map) && narrow_depth.zero? &&
        !(defined?($game_temp) && $game_temp && $game_temp.in_battle)
    end

    def self.resize(width)
      return if Graphics.width == width
      Graphics.resize_screen(width, HEIGHT)
      # The engine fits a new size to the window only when the window itself
      # resizes, which never happens on Android: setting this redoes the fit.
      Graphics.fixed_aspect_ratio = true if Graphics.respond_to?(:fixed_aspect_ratio=)
      fit_viewports
    end

    def self.wide!
      resize(WIDE) if enabled?
    end

    def self.narrow!
      resize(NARROW)
    end

    # Viewports the map scripts make once, at the 4:3 size.
    def self.fit_viewports
      if defined?(Spriteset_Map)
        %i[@@viewport0 @@viewport3].each do |name|
          next unless Spriteset_Map.class_variable_defined?(name)
          Spriteset_Map.class_variable_get(name).rect.set(0, 0, Graphics.width, HEIGHT)
        end
      end
      # Pictures and the timer were placed for 4:3: they stay in the middle.
      if defined?(Spriteset_Global) && Spriteset_Global.class_variable_defined?(:@@viewport2)
        offset = wide? ? side : 0
        Spriteset_Global.class_variable_get(:@@viewport2).rect.set(offset, 0, NARROW, HEIGHT)
      end
    end

    def self.while_narrow
      @narrow_depth = narrow_depth + 1
      narrow!
      yield
    ensure
      @narrow_depth -= 1
      wide! if map_shown?
    end

    # The map's camera keeps the player in the middle of the wide screen.
    def self.center_player!
      return unless defined?(Game_Player) && defined?(Game_Map)
      width = enabled? ? WIDE : NARROW
      value = ((width / 2) - (Game_Map::TILE_WIDTH / 2)) * Game_Map::X_SUBPIXELS
      Game_Player.send(:remove_const, :SCREEN_CENTER_X) if Game_Player.const_defined?(:SCREEN_CENTER_X, false)
      Game_Player.const_set(:SCREEN_CENTER_X, value)
    end

    # A loaded game keeps the camera it was saved with, placed for 4:3.
    def self.recenter!
      return unless wide? && defined?($game_player) && $game_player && defined?($game_map) && $game_map
      $game_player.center($game_player.x, $game_player.y)
    end

    module MapScene
      def main
        IndigoAndroid::Widescreen.wide!
        IndigoAndroid::Widescreen.recenter!
        super
      ensure
        IndigoAndroid::Widescreen.narrow! unless $scene.is_a?(Scene_Map)
      end
    end

    module FadeHook
      def pbFadeOutIn(*arguments, &block)
        super(*arguments) do
          value = nil
          IndigoAndroid::Widescreen.while_narrow { value = block ? block.call : 0 }
          value
        end
      end
    end

    module BattleScene
      def pbStartBattle(*arguments)
        widescreen = IndigoAndroid::Widescreen
        unless @indigo_narrow
          @indigo_narrow = true
          widescreen.instance_variable_set(:@narrow_depth, widescreen.narrow_depth + 1)
          widescreen.narrow!
        end
        super
      end

      def pbEndBattle(*arguments)
        super
      ensure
        if @indigo_narrow
          @indigo_narrow = false
          widescreen = IndigoAndroid::Widescreen
          widescreen.instance_variable_set(:@narrow_depth, [widescreen.narrow_depth - 1, 0].max)
          widescreen.wide! if defined?($scene) && $scene.is_a?(Scene_Map) && widescreen.narrow_depth.zero?
        end
      end
    end

    def self.install!
      return unless enabled? && defined?(Scene_Map) && defined?(Graphics) && Graphics.respond_to?(:resize_screen)
      center_player!
      Scene_Map.prepend(MapScene) unless Scene_Map.ancestors.include?(MapScene)
      Object.prepend(FadeHook) unless Object.ancestors.include?(FadeHook)
      if defined?(Battle::Scene)
        Battle::Scene.prepend(BattleScene) unless Battle::Scene.ancestors.include?(BattleScene)
      end
      wide! if map_shown?
    rescue StandardError => error
      @enabled = false
    end
  end
end
