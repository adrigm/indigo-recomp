# SPDX-License-Identifier: GPL-3.0-only
# Isolated test for the wide map: when the top screen is wide or 4:3, where
# the camera stays, and that the setting, menus, battles and pictures switch
# it. Every engine and game class here is a small stand-in.
module Android
  class << self
    attr_accessor :wide_map
    def bridge(command, _value)
      raise "unexpected bridge method #{command}" unless command == "indigo.widescreen"
      wide_map ? "1" : "0"
    end
  end
end
Android.wide_map = true

module Graphics
  class << self
    attr_accessor :frame_count, :resizes, :fits
    def width
      @width
    end

    def resize_screen(width, height)
      raise "height changed" unless height == 384
      @width = width
      self.resizes += 1
    end

    def fixed_aspect_ratio=(_value)
      self.fits += 1
    end

    def update
      self.frame_count += 1
    end
  end
end
Graphics.instance_variable_set(:@width, 512)
Graphics.frame_count = 0
Graphics.resizes = 0
Graphics.fits = 0

class Rect
  attr_reader :x, :width
  def set(x, _y, width, _height)
    @x = x
    @width = width
  end
end

class Viewport
  attr_reader :rect
  def initialize
    @rect = Rect.new
    @rect.set(0, 0, 512, 384)
  end
end

class Spriteset_Map
  @@viewport0 = Viewport.new
  @@viewport3 = Viewport.new
  def self.panorama
    @@viewport0
  end
end

class Spriteset_Global
  @@viewport2 = Viewport.new
  def self.pictures
    @@viewport2
  end
end

Metadata = Struct.new(:snap_edges)

class Game_Map
  TILE_WIDTH = 32
  X_SUBPIXELS = 4
  REAL_RES_X = TILE_WIDTH * X_SUBPIXELS
  attr_accessor :width, :metadata
  attr_reader :display_x

  def initialize
    @width = 60
    @display_x = 0
    @metadata = Metadata.new(true)
  end

  # As the game's own: kept inside the map when its edges snap.
  def display_x=(value)
    @display_x = value
    return unless metadata&.snap_edges
    max_x = (width - (Graphics.width.to_f / TILE_WIDTH)) * REAL_RES_X
    @display_x = [0, [@display_x, max_x].min].max
  end
end

class Game_Player
  SCREEN_CENTER_X = ((512 / 2) - (32 / 2)) * 4
  attr_accessor :x, :y, :real_x

  def center(x, _y)
    $game_map.display_x = (x * Game_Map::REAL_RES_X) - SCREEN_CENTER_X
  end

  def place(x)
    @x = x
    @y = 5
    @real_x = x * Game_Map::REAL_RES_X
  end
end

Temp = Struct.new(:in_battle, :message_window_showing)
Picture = Struct.new(:name)
Screen = Struct.new(:pictures)

class TilemapRenderer
  attr_reader :columns
  def initialize
    @columns = (Graphics.width / 32.0).ceil + 1
  end
end

class Scene_Map
  attr_reader :seen_width
  def main
    @seen_width = Graphics.width
    $scene = $next_scene
  end
end

class Scene_Title; end

def pbFadeOutIn(_z = 99999, _nofadeout = false)
  yield
end

def pbFadeOutInWhite(_z = 99999, _nofadeout = false)
  yield
end

def pbFadeOutInWithUpdate(_sprites, _z = 99999, _nofadeout = false)
  yield
end

module Battle
  class Scene
    attr_reader :widths
    def initialize
      @widths = []
    end

    def pbStartBattle(_battle)
      @widths << Graphics.width
    end

    def pbEndBattle(_result)
      @widths << Graphics.width
    end
  end
end

# The intro, the battle, then the map fading back in, as the game's own.
def pbBattleAnimation(_bgm = nil, _type = 0, _foe = nil)
  $game_temp.in_battle = true
  $fade_layer = Graphics.width
  Graphics.update
  $intro_width = Graphics.width
  yield if block_given?
  $fade_in_width = Graphics.width
  $game_temp.in_battle = false
end

def pbEvolutionCheck
  $evolution_width = Graphics.width
end

def pbGetKeyItem(item, quantity: 1)
  [item, quantity, Graphics.width]
end

class DP_PauseMenu
  def initialize
    @width = Graphics.width
    main
  end

  def main
    $menu_width = [@width, Graphics.width]
  end
end

class PokemonMartScreen
  def pbBuyScreen
    Graphics.width
  end

  def pbSellScreen
    Graphics.width
  end
end

load File.expand_path("../android/adapter/indigo_widescreen.rb", __dir__)

$failures = 0
$checks = 0
def check(actual, expected, label)
  $checks += 1
  return if actual == expected
  $failures += 1
  warn "#{label}: expected #{expected.inspect}, got #{actual.inspect}"
end

def frames(count)
  count.times { Graphics.update }
end

widescreen = IndigoAndroid::Widescreen
$game_map = Game_Map.new
$game_player = Game_Player.new
$game_player.place(20)
$game_temp = Temp.new(false)
$game_screen = Screen.new([nil] + Array.new(100) { Picture.new("") })
$scene = Scene_Map.new
$game_player.center(20, 5)
check($game_map.display_x, 20 * 128 - 960, "the saved camera follows the player in 4:3")

widescreen.install!
check(Graphics.width, 684, "the map turns wide")
check(Graphics.fits, 1, "the picture is fitted to the screen again")
check(Game_Player::SCREEN_CENTER_X, (342 - 16) * 4, "the middle of the wide screen")
check($game_map.display_x, 20 * 128 - 1304, "the camera still has the player in the middle")
check([Spriteset_Map.panorama.rect.width, Spriteset_Global.pictures.rect.x], [684, 86],
      "panorama fills the screen; pictures stay in the middle")
check(TilemapRenderer.new.columns, 23, "tiles laid out for the wide screen")

value = pbFadeOutIn { [Graphics.width, $game_map.display_x] }
check(value, [512, 20 * 128 - 960], "a menu behind a fade is 4:3, with the player in the middle")
check(Graphics.width, 684, "and the map is wide again afterwards")
check(pbFadeOutIn { 99999 }, 99999, "what the menu answers still reaches the fade")
inner = nil
pbFadeOutInWhite { pbFadeOutInWithUpdate({}) { inner = Graphics.width }; check(Graphics.width, 512, "still 4:3 between nested menus") }
check([inner, Graphics.width], [512, 684], "nested fades")
check(TilemapRenderer.new.columns, 23, "tiles laid out wide even while 4:3")
Graphics.instance_variable_set(:@width, 684)

scene = Battle::Scene.new
pbBattleAnimation do
  scene.pbStartBattle(nil)
  frames(8)
  scene.pbEndBattle(nil)
  pbEvolutionCheck
end
check($evolution_width, 512, "an evolution after the battle is 4:3")
check($fade_layer, 684, "the intro's fade layer covers the wide screen")
check($intro_width, 512, "the battle intro is 4:3 from its first frame")
check(scene.widths, [512, 512], "battles are 4:3")
check($fade_in_width, 684, "the map fades back in wide")
check(Graphics.width, 684, "and stays wide")
other = Battle::Scene.new
other.pbStartBattle(nil)
check(Graphics.width, 512, "a battle without the intro is 4:3 too")
other.pbEndBattle(nil)
check(Graphics.width, 684, "and the map after it wide")

DP_PauseMenu.new
check([$menu_width, Graphics.width], [[512, 512], 684], "the original pause menu is laid out and shown in 4:3")
check([PokemonMartScreen.new.pbBuyScreen, PokemonMartScreen.new.pbSellScreen, Graphics.width], [512, 512, 684],
      "shops are 4:3")
check(pbGetKeyItem(:BIKE, quantity: 2), [:BIKE, 2, 512], "a key item screen is 4:3 and keeps its arguments")
check(Object.private_method_defined?(:pbGetKeyItem), true, "the game's functions stay private")
pbBattleAnimation
check([$intro_width, Graphics.width], [512, 684], "a battle intro without a battle leaves the map wide")

$game_screen.pictures[3].name = "cutscene"
frames(4)
check(Graphics.width, 512, "a picture on the map makes it 4:3")
check($game_map.display_x, 20 * 128 - 960, "with the player in the middle")
$game_screen.pictures[3].name = ""
frames(4)
check(Graphics.width, 684, "and wide again when it goes")

$game_map.display_x = 20 * 128 - 1304 + 3 * 128
frames(1) until Graphics.frame_count % 4 == 3
$game_screen.pictures[1].name = "x"
frames(1)
check($game_map.display_x, 20 * 128 - 960 + 3 * 128, "a camera an event moved keeps its middle")
$game_screen.pictures[1].name = ""
frames(4)
check($game_map.display_x, 20 * 128 - 1304 + 3 * 128, "both ways")

$game_player.place(2)
$game_map.display_x = 0
pbFadeOutIn { check($game_map.display_x, 0, "next to the edge the camera stays at the edge") }
check($game_map.display_x, 0, "at the edge, wide too")

$game_temp.message_window_showing = true
Android.wide_map = false
frames(widescreen::SETTING_EVERY + 4)
check(Graphics.width, 684, "an open text box keeps its width")
$game_screen.pictures[2].name = "x"
frames(8)
check(Graphics.width, 684, "even when a picture shows")
$game_screen.pictures[2].name = ""
$game_temp.message_window_showing = false
frames(4)
check(Graphics.width, 512, "turning the setting off makes the map 4:3")
check(Game_Player::SCREEN_CENTER_X, 960, "with the original middle")
Android.wide_map = true
frames(widescreen::SETTING_EVERY + 4)
check(Graphics.width, 684, "and on again, wide")

$next_scene = Scene_Title.new
map = Scene_Map.new
$scene = map
Graphics.instance_variable_set(:@width, 512)
$game_player.place(20)
$game_map.display_x = 20 * 128 - 960
map.main
check(map.seen_width, 684, "a map scene starts wide")
check(Graphics.width, 512, "the title screen is 4:3")

resizes = Graphics.resizes
$scene = Scene_Title.new
widescreen.sync!
check(Graphics.resizes, resizes, "nothing changes when nothing should")

if $failures.zero?
  puts "#{$checks} comprobaciones del mapa panorámico correctas"
else
  warn "#{$failures} de #{$checks} comprobaciones fallaron"
  exit 1
end
