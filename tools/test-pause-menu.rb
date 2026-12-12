# SPDX-License-Identifier: GPL-3.0-only
# Isolated test for the pause menu adapter: what the panel is told, which game
# functions each entry calls, what each one answers, and when B is redirected.
# Every game function here is a stand-in that records its call.
$calls = []
def record(*call)
  $calls << call
end

module Android
  class << self
    attr_accessor :answer, :asked, :fps, :run_held, :language
    def bridge(command, value)
      if command == "fps"
        (self.fps ||= []) << value
        return ""
      end
      return run_held ? "1" : "0" if command == "indigo.run.held"
      return language.to_s if command == "indigo.language"
      raise "unexpected bridge method #{command}" unless command == "indigo.menu.request"
      self.asked += 1
      answer
    end
  end
end
Android.asked = 0

class Scene_Map
  def call_menu
    record(:original_menu)
  end
end

load File.expand_path("../android/adapter/indigo_lang.rb", __dir__)
load File.expand_path("../android/adapter/indigo_party.rb", __dir__)
load File.expand_path("../android/adapter/indigo_exploration_commands.rb", __dir__)
load File.expand_path("../android/adapter/indigo_pause_menu.rb", __dir__)

Struct.new("Temp", :in_menu, :menu_calling, :fly_destination)
Struct.new("Global", :vial_charges, :max_vial_charges, :infRepel, :challenge_lives, :pokedexDex)
Struct.new("Dex", :accessible_dexes)
Struct.new("Player", :has_pokedex, :party, :name, :gender, :pokedex)

class FakeMap
  attr_accessor :need_refresh
  def update
    record(:map_update)
  end
end

class FakePlayerEvent
  def straighten
    record(:straighten)
  end
end

class FakeVariables
  def initialize
    @data = []
  end
  def [](index)
    @data[index]
  end
  # Like Essentials: any write asks the map to refresh.
  def []=(index, value)
    @data[index] = value
    $game_map.need_refresh = true
  end
end

class FakeBag
  def initialize(*items)
    @items = items
  end
  def has?(item)
    @items.include?(item)
  end
end

module LevelCapsEX
  class << self
    attr_accessor :cap
  end
  module_function
  def level_cap
    $game_variables[40] = LevelCapsEX.cap
    LevelCapsEX.cap
  end
end

module ChallengeModes
  class << self
    attr_accessor :lives_mode
  end
  def self.on?(mode)
    mode == :MODOVIDAS && lives_mode
  end
end

module PBDayNight
  def self.isNight?
    true
  end
end

ADD_POKERIDER_SHORTCUT_IN_MENU = true

# Screens: each records its name and whatever $game_temp.in_menu was meanwhile.
class FakeScene; end
class PokemonPokedex_Scene < FakeScene; end
class PokemonPokedexMenu_Scene < FakeScene; end
class PokemonParty_Scene < FakeScene; end
class PokemonBag_Scene < FakeScene; end
class PokemonTrainerCard_Scene < FakeScene; end
class PokemonSave_Scene < FakeScene; end
class PokemonOption_Scene < FakeScene; end

class FakeScreen
  class << self
    attr_accessor :result
  end
  def initialize(*_arguments); end
  def pbStartScreen
    record(self.class.name.to_sym, $game_temp.in_menu)
    self.class.result
  end
end
class PokemonPokedexScreen < FakeScreen; end
class PokemonPokedexMenuScreen < FakeScreen; end
class PokemonTrainerCardScreen < FakeScreen; end
class PokemonOptionScreen < FakeScreen; end
class PokemonBagScreen < FakeScreen; end
class PokemonPartyScreen < FakeScreen
  def pbPokemonScreen
    pbStartScreen
  end
end
class PokemonSaveScreen < FakeScreen
  def pbSaveScreen(quiet = false)
    record(:save, quiet, $game_temp.in_menu)
    self.class.result
  end
end

module SaveData
  def self.mark_values_as_unloaded
    record(:unloaded)
  end
end

class FakeTitleScene
  def dispose
    record(:dispose)
  end
end

$answers = {}
def pbFadeOutIn(*_arguments)
  yield
end
def pbSEPlay(name)
  record(:se, name)
end
def pbUpdateSceneMap
  record(:update_scene_map)
end
def pbConfirmMessage(text)
  record(:confirm, text)
  $answers[:confirm]
end
def pbBGMFade(_seconds); end
def pbBGSFade(_seconds); end
def pbCallTitle
  :title
end
def pbUseHiddenMove(pokemon, move)
  record(:hidden_move, pokemon, move, $game_temp.in_menu)
end
def pbUseKeyItemInField(item)
  record(:key_item, item, $game_temp.in_menu)
end
def pb_can_fly_pokerider?(messages)
  record(:can_fly, messages)
  $answers[:can_fly]
end
def pokerider
  record(:pokerider)
  $game_temp.fly_destination = [1, 2, 3]
  $answers[:pokerider]
end
def pokerider_fly
  record(:pokerider_fly)
  $answers[:fly]
end
def use_pokevial
  record(:vial, $game_temp.in_menu)
end
def pbStartRadar
  record(:radar)
end
def pbToggleInfiniteRepel
  record(:repel)
end

def check(actual, expected, what)
  raise "#{what}: got #{actual.inspect}, expected #{expected.inspect}" unless actual == expected
  $passed += 1
end
$passed = 0

menu = IndigoAndroid::PauseMenu
$game_temp = Struct::Temp.new(false, false, nil)
$game_map = FakeMap.new
$game_player = FakePlayerEvent.new
$game_variables = FakeVariables.new
$PokemonGlobal = Struct::Global.new(nil, nil, true, 3, nil)
$bag = FakeBag.new(:POKERIDER, :VIAL, :RADAR, :INFREPEL)
LevelCapsEX.cap = 50
ChallengeModes.lives_mode = true
player = Struct::Player.new(true, [:pikachu], "Rojo", 1, Struct::Dex.new([0]))

# What the panel shows.
state = menu.state(player)
check(state["entries"].map { |entry| entry["id"] }, %w[pokedex party bag card save options title], "entries")
check(state["entries"][3]["label"], "Rojo", "trainer card label")
check(state["shortcuts"], [
  { "id" => "rider", "label" => "Volar" },
  { "id" => "vial", "label" => "Vial (1/1)", "on" => true },
  { "id" => "radar", "label" => "Radar" },
  { "id" => "repel", "label" => "Rep. Inf.", "on" => true }
], "shortcuts")
check([state["levelCap"], state["lives"], state["night"], state["gender"]], [50, 3, true, 1], "status line")
check(menu.choices(state), %w[pokedex party bag card save options title rider vial radar repel], "choices")

# Reading the level cap writes it to a game variable; the map is refreshed
# only when that write changes the value.
$game_map.need_refresh = false
menu.state(player)
check($game_map.need_refresh, false, "unchanged level cap leaves the map alone")
LevelCapsEX.cap = 55
menu.state(player)
check($game_map.need_refresh, true, "a new level cap refreshes the map")
$game_map.need_refresh = false

beginner = Struct::Player.new(false, [], "Azul", 0, Struct::Dex.new([]))
$bag = FakeBag.new(:EMPTYVIAL)
$PokemonGlobal.vial_charges = 0
$PokemonGlobal.max_vial_charges = 3
ChallengeModes.lives_mode = false
early = menu.state(beginner)
check(early["entries"].map { |entry| entry["id"] }, %w[bag card save options title], "entries without Pokédex or team")
check(early["shortcuts"], [{ "id" => "vial", "label" => "Vial (0/3)", "on" => false }], "empty vial")
check([early["lives"], early["gender"]], [nil, 0], "no lives outside the mode")
check(menu.run("pokedex", beginner), "unavailable", "an entry the menu does not show")
check(menu.run("anything", player), "invalid", "an unknown entry")

$bag = FakeBag.new(:POKERIDER, :VIAL, :RADAR, :INFREPEL)
$PokemonGlobal.vial_charges = nil
$PokemonGlobal.max_vial_charges = nil

# Each entry, as the original menu runs it.
$calls = []
check(menu.run("pokedex", player), "opened", "Pokédex keeps the menu open")
check($PokemonGlobal.pokedexDex, 0, "the only Pokédex is chosen")
check($calls, [[:straighten], [:map_update], [:PokemonPokedexScreen, true]], "Pokédex inside the menu")
check($game_temp.in_menu, false, "in_menu restored")

$calls = []
player.pokedex = Struct::Dex.new([0, 1])
menu.run("pokedex", player)
check($calls.last, [:PokemonPokedexMenuScreen, true], "several Pokédex open their list")

PokemonPartyScreen.result = nil
check(menu.run("party", player), "opened", "team without a field move")
PokemonPartyScreen.result = [:CUT, :pikachu]
$calls = []
check(menu.run("party", player), "ok", "a field move closes the menu")
check($calls.last, [:hidden_move, :CUT, :pikachu, false], "the move runs on the map, after the menu")

PokemonBagScreen.result = nil
check(menu.run("bag", player), "opened", "bag without an item")
PokemonBagScreen.result = :BICYCLE
$calls = []
check(menu.run("bag", player), "ok", "a key item closes the menu")
check($calls.last, [:key_item, :BICYCLE, false], "the item runs on the map")

check(menu.run("card", player), "opened", "trainer card")
check(menu.run("options", player), "opened", "options")

PokemonSaveScreen.result = false
check(menu.run("save", player), "opened", "save cancelled")
PokemonSaveScreen.result = true
check(menu.run("save", player), "ok", "saved")

$answers[:confirm] = false
$calls = []
check(menu.run("title", player), "opened", "Salir declined")
check($calls.any? { |call| call[0] == :save }, false, "no save offer when declined")
$answers[:confirm] = true
$scene = FakeTitleScene.new
$calls = []
check(menu.run("title", player), "ok", "Salir confirmed")
check($calls.select { |call| %i[confirm save dispose unloaded].include?(call[0]) }, [
  [:confirm, IndigoAndroid::PauseMenu::TITLE_QUESTION[0]], [:save, true, true], [:dispose], [:unloaded]
], "Salir offers to save and goes to the title")
check($scene, :title, "title scene")

$answers[:can_fly] = false
$calls = []
check(menu.run("rider", player), "no_effect", "Pokérider where flying is not allowed")
check($calls, [[:can_fly, true]], "the game explains why; the fly map stays closed")
$answers[:can_fly] = true
$answers[:pokerider] = true
$answers[:fly] = false
check(menu.run("rider", player), "no_effect", "flight refused")
check($game_temp.fly_destination, nil, "no destination left behind")
$answers[:fly] = true
check(menu.run("rider", player), "ok", "flown")
$answers[:pokerider] = false
check(menu.run("rider", player), "opened", "fly map closed without a destination")

$calls = []
check([menu.run("vial", player), menu.run("radar", player), menu.run("repel", player)],
      %w[opened opened opened], "shortcuts keep the menu open")
check($calls.map(&:first) - %i[straighten map_update], %i[vial radar repel], "shortcut functions")

# The look the companion copies from the game's options.
check(menu.look, nil, "no options loaded yet")
module Settings
  MENU_WINDOWSKINS = ["black", "choice 2", "../escape"].freeze
end
Struct.new("System", :frame, :sevolume)
$PokemonSystem = Struct::System.new(1, 80)
check(menu.look, { "menuSkin" => "choice 2", "seVolume" => 80, "language" => "" }, "menu frame and volume")
$PokemonSystem = Struct::System.new(2, 140)
check(menu.look, { "seVolume" => 100, "language" => "" }, "an unsafe frame name is left out and the volume capped")
$PokemonSystem = Struct::System.new(9, nil)
check(menu.look, { "language" => "" }, "a frame out of the list")

# The English edition: the player picks Español or English, and the menu
# follows with the names that edition's own menu gives its entries.
lang = IndigoAndroid::Lang
check(lang.code, "", "the Spanish edition offers no language")
module Settings
  LANGUAGES = [["Español", "español"], ["English", "english"]].freeze
end
Struct.new("LanguageSystem", :frame, :sevolume, :language)
$PokemonSystem = Struct::LanguageSystem.new(0, 50, 0)
check([lang.code, menu.look["language"]], %w[es es], "Español picked in the English edition")
check(menu.state(player)["entries"].map { |entry| entry["label"] }[2..],
      %w[Bolsa Rojo Guardar Opciones Salir], "Spanish entries")
$PokemonSystem = Struct::LanguageSystem.new(0, 50, 1)
check([lang.code, menu.look["language"]], %w[en en], "English picked")
english = menu.state(player)
check(english["entries"].map { |entry| entry["label"] },
      %w[Pokédex Pokémon Bag Rojo Save Options Exit], "English entries")
check(english["shortcuts"].map { |entry| entry["label"] }, ["Fly", "Vial (1/1)", "Radar", "Inf. Rep."],
      "English shortcuts")
$answers[:confirm] = false
$calls = []
menu.run("title", player)
check($calls.select { |call| call[0] == :confirm },
      [[:confirm, "Are you sure you want to quit to the title screen?"]], "the English question before Exit")

# Ajustes › Idioma fixed to English while the game runs in Spanish: the panel
# follows the app, and what the game shows itself follows the game.
$PokemonSystem = Struct::LanguageSystem.new(0, 50, 0)
Android.language = "en"
lang.forget
check([lang.code, menu.look["language"]], %w[es es], "the game still reports Spanish")
check(menu.state(player)["entries"].map { |entry| entry["label"] }[2..],
      %w[Bag Rojo Save Options Exit], "the panel's menu in the app's English")
$calls = []
menu.run("title", player)
check($calls.select { |call| call[0] == :confirm }, [[:confirm, IndigoAndroid::PauseMenu::TITLE_QUESTION[0]]],
      "the game asks in its own Spanish")
Android.language = "es"
lang.forget
$PokemonSystem = Struct::LanguageSystem.new(0, 50, 1)
check(menu.state(player)["entries"].map { |entry| entry["label"] }[2..],
      %w[Bolsa Rojo Guardar Opciones Salir], "the app fixed to Spanish with the game in English")
Android.language = "xx"
lang.forget
check(lang.app_code, "en", "an answer the adapter does not know follows the game")
Android.language = nil
lang.forget

$PokemonSystem = Struct::LanguageSystem.new(0, 50, 7)
check(lang.code, "es", "a language out of the list falls back to the first")
check([lang.name("English"), lang.name("ESPAÑOL"), lang.name("deutsch"), lang.name(nil)], ["en", "es", "", ""],
      "message file names")
$PokemonSystem = Struct::System.new(9, nil)

# Icon rows for the party screen's status and type pictures.
module GameData
  Entry = Struct.new(:id, :icon_position)
  module Status
    ROWS = { SLEEP: 0, POISON: 1, BURN: 2, PARALYSIS: 3, FROZEN: 4 }.freeze
    def self.try_get(id)
      ROWS.key?(id) ? Entry.new(id, ROWS[id]) : nil
    end
    def self.count
      6
    end
  end
  module Type
    def self.try_get(id)
      { FIRE: Entry.new(:FIRE, 9), ODD: Entry.new(:ODD, "x") }[id]
    end
  end
end
Struct.new("Mon", :fainted?, :pokerusStage)
party = IndigoAndroid::PartyAdapter
check(party.status_icon(Struct::Mon.new(true, 0), :BURN), 5, "fainted wins over a status")
check(party.status_icon(Struct::Mon.new(false, 0), :BURN), 2, "a status")
check(party.status_icon(Struct::Mon.new(false, 1), :NONE), 6, "Pokérus with no status")
check(party.status_icon(Struct::Mon.new(false, 0), :NONE), nil, "healthy")
check([party.icon_row(GameData::Type, :FIRE), party.icon_row(GameData::Type, :ODD),
       party.icon_row(GameData::Type, :NOPE)], [9, nil, nil], "type rows")

# The side menu's FPS counter: once a second, rounded.
module Graphics
  def self.average_frame_rate
    39.6
  end
end
party.instance_variable_set(:@bridge_supported, true)
3.times { party.report_fps }
check(Android.fps, ["40"], "one report a second")
party.instance_variable_set(:@next_fps, nil)
party.report_fps
check(Android.fps, %w[40 40], "the next second reports again")

# B on the map.
IndigoAndroid::PartyAdapter.instance_variable_set(:@battle_companion_visible, false)
Android.answer = "ok"
check(menu.redirect?, false, "no panel on the other screen")
check(Android.asked, 0, "Android is not asked without the panel")
IndigoAndroid::PartyAdapter.instance_variable_set(:@battle_companion_visible, true)
Android.answer = "no"
check(menu.redirect?, false, "the player chose the original menu")
Android.answer = "ok"
check(menu.redirect?, true, "the panel takes the menu")

# L2 or R2 held on the controller: the game's own run rule sees its run button pressed.
module Input
  ACTION = :action
  class << self
    attr_accessor :pressed
    def press?(button)
      (pressed || []).include?(button)
    end
  end
end
module Graphics
  class << self
    attr_accessor :frame_count
  end
end
Graphics.frame_count = 0
class Game_Player
  attr_accessor :always_run, :blocked
  def can_run?
    return false if blocked
    always_run ^ Input.press?(Input::ACTION)
  end
end
menu.install!
menu.install!
check(Game_Player.ancestors.count(IndigoAndroid::PauseMenu::PlayerRun), 1, "run hook installed once")
runner = Game_Player.new
Android.run_held = false
check(runner.can_run?, false, "walks without the run button")
Graphics.frame_count += 1
Android.run_held = true
check(runner.can_run?, true, "L2 held runs")
check(Input.press?(Input::ACTION), false, "the run button is pressed only inside can_run?")
runner.always_run = true
check(runner.can_run?, false, "L2 held walks when the game is set to always run")
runner.always_run = false
runner.blocked = true
check(runner.can_run?, false, "the game's own rules still stop running")
runner.blocked = false
Android.run_held = false
check(runner.can_run?, true, "the answer is kept for the rest of the frame")
Graphics.frame_count += 1
check(runner.can_run?, false, "released on the next frame")
check(Scene_Map.ancestors.count(IndigoAndroid::PauseMenu::MapMenuHook), 1, "hook installed once")
$calls = []
$game_temp.menu_calling = true
Scene_Map.new.call_menu
check([$calls, $game_temp.menu_calling], [[[:se, "Voltorb Flip point"]], false], "B opens the panel")
Android.answer = "no"
$calls = []
Scene_Map.new.call_menu
check($calls, [[:original_menu]], "B opens the original menu")

puts "#{$passed} comprobaciones del menú de pausa correctas"
