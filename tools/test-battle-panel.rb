# SPDX-License-Identifier: GPL-3.0-only
# Isolated test for the battle adapter's side of the companion. The Bag: the
# choices the panel is given (items with their pictures, then one choice per
# pocket) and how a pocket asked for by the panel is reached with LEFT and
# RIGHT, one press a frame, as the player would. The commands: with the
# companion showing them, the d-pad on the game moves the game's cursor the
# way the panel lays them out, and each turn's command menu starts on Fight.
# The Bag and the command menu here are stand-ins that move the way Añil's do.

module Input
  USE = 13
  BACK = 12
  LEFT = 14
  RIGHT = 16
  UP = 18
  DOWN = 19
  ACTION = 17

  class << self
    attr_accessor :pressed
    def update; end

    def trigger?(key)
      (pressed || []).include?(key)
    end

    def repeat?(key)
      trigger?(key)
    end
  end
end

module Settings
  def self.bag_pocket_names
    ["Objetos", "Medicinas", "Poké Balls", "MTs y MOs", "Bayas", "Mega Piedras", "Obj. Batalla", "Obj. Clave"]
  end
end

module GameData
  class Item
    Data = Struct.new(:name)
    NAMES = { POTION: "Poción", SUPERPOTION: "Superpoción", POKEBALL: "Poké Ball", ORANBERRY: "Baya Aranja",
              XATTACK: "Ataque X", REPEL: "Repelente", GREATBALL: "Super Ball" }.freeze
    def self.try_get(id)
      NAMES[id] && Data.new(NAMES[id])
    end
  end
end

module IndigoAndroid
  module PartyAdapter
    class << self
      attr_accessor :requests, :finished
      def battle_choice_pending?
        !requests.empty?
      end

      def take_battle_choice(live)
        request = requests.shift
        return nil unless request
        label = request[1]
        option = live["options"].find { |entry| entry["label"] == label }
        [request[0], option ? option["token"] : label]
      end

      def finish_command(id, code)
        finished << [id, code]
      end

      attr_writer :visible
      def battle_companion_visible?
        @visible != false
      end
    end
  end
end
IndigoAndroid::PartyAdapter.requests = []
IndigoAndroid::PartyAdapter.finished = []

load File.expand_path("../android/adapter/indigo_lang.rb", __dir__)
load File.expand_path("../android/adapter/indigo_battle.rb", __dir__)
Input.singleton_class.prepend(IndigoAndroid::BattleAdapter::InputHook)

$failures = 0
$checks = 0
def check(actual, expected, label = nil)
  $checks += 1
  return if actual == expected
  $failures += 1
  warn "#{label || 'check'}: expected #{expected.inspect}, got #{actual.inspect}"
end

class FakeBag
  def initialize(pockets)
    @pockets = pockets
  end
end

class FakeItemWindow
  attr_accessor :pocket, :index
  def initialize(pocket)
    @pocket = pocket
    @index = 0
  end

  def disposed?
    false
  end

  def visible
    true
  end
end

# What PokemonBag_Scene#pbChooseItem does with LEFT and RIGHT while choosing:
# the next pocket that has something the filter lets through.
class FakeBagScene
  attr_reader :sounds
  def initialize(pockets, filter)
    @bag = FakeBag.new(pockets)
    @filterlist = filter
    @sprites = { "itemlist" => FakeItemWindow.new(2) }
    @pockets = pockets
    @sounds = 0
  end

  def window
    @sprites["itemlist"]
  end

  def frame
    Input.update
    IndigoAndroid::BattleAdapter.family_frame(self)
    last = @pockets.length - 1
    [[Input::LEFT, -1], [Input::RIGHT, 1]].each do |key, step|
      next unless Input.trigger?(key)
      pocket = window.pocket
      loop do
        pocket = step < 0 ? (pocket == 1 ? last : pocket - 1) : (pocket == last ? 1 : pocket + 1)
        break if pocket == window.pocket || @filterlist[pocket].length > 0
      end
      window.pocket = pocket
      @sounds += 1
    end
  end
end

pockets = [nil, [[:REPEL, 2]], [[:POTION, 3], [:SUPERPOTION, 1]], [[:POKEBALL, 5]], [], [[:ORANBERRY, 1]], [],
           [[:XATTACK, 2]], []]
# In battle the filter keeps what can be used there: no Repel.
filter = [nil, [], [0, 1], [0], [], [0], [], [0], []]
scene = FakeBagScene.new(pockets, filter)
adapter = IndigoAndroid::BattleAdapter
adapter.instance_variable_set(:@thread, Thread.current)
adapter.begin_battle(Object.new, Object.new)

adapter.with_context(scene, :bag, "item", 0, prompt: "¿Qué objeto?") do
  scene.frame
  live = adapter.snapshot
  labels = live["options"].map { |option| option["label"] }
  check(labels, ["Poción", "Superpoción", "Medicinas", "Poké Balls", "Bayas", "Obj. Batalla"], "choices")
  check(live["options"][0]["item"], "POTION", "item picture")
  check(live["options"][0]["detail"], "×3", "quantity")
  medicine = live["options"].find { |option| option["label"] == "Medicinas" }
  check([medicine["pocket"], medicine["current"], medicine["detail"]], [2, true, "2"], "shown pocket")
  balls = live["options"].find { |option| option["label"] == "Poké Balls" }
  check([balls["pocket"], balls["current"]], [3, false], "other pocket")
  check(live["prompt"], "Medicinas · ¿Qué objeto?", "prompt")

  # Obj. Batalla (7) is nearer going left: 2 → 7 skips nothing on the way back round.
  check(adapter.pocket_key(adapter.context, 7), :LEFT, "shorter way")
  check(adapter.pocket_key(adapter.context, 3), :RIGHT, "next pocket")

  IndigoAndroid::PartyAdapter.requests << ["c1", "Bayas"]
  20.times { scene.frame }
  check(scene.window.pocket, 5, "reached the berries")
  check(scene.sounds, 2, "one press per pocket on the way")
  check(IndigoAndroid::PartyAdapter.finished, [["c1", "ok"]], "answered once, at the end")

  IndigoAndroid::PartyAdapter.requests << ["c2", "Bayas"]
  scene.frame
  check(IndigoAndroid::PartyAdapter.finished.last, ["c2", "ok"], "already there")
  check(scene.sounds, 2, "no press when already there")

  IndigoAndroid::PartyAdapter.requests << ["c3", "Obj. Batalla"]
  scene.frame
  check(adapter.context[:pocket_goal] && adapter.context[:pocket_goal][:key], :RIGHT, "on its way")
end
check(IndigoAndroid::PartyAdapter.finished.last, ["c3", "stale"], "a Bag closed on the way answers")

# The command menu: what Battle::Scene#pbCommandMenuEx does with the d-pad,
# round its two-by-two grid (Fight, Bag / Party, Run).
class FakeCommandWindow
  attr_accessor :index
  def initialize
    @index = 0
  end

  def disposed?
    false
  end

  def visible
    true
  end
end

class FakeBattleScene
  def initialize
    @sprites = { "commandWindow" => FakeCommandWindow.new }
  end

  def window
    @sprites["commandWindow"]
  end

  def press(key)
    Input.pressed = [key]
    Input.update
    IndigoAndroid::BattleAdapter.scene_frame(self, window)
    if Input.trigger?(Input::LEFT)
      window.index -= 1 if (window.index & 1) == 1
    elsif Input.trigger?(Input::RIGHT)
      window.index += 1 if (window.index & 1).zero?
    elsif Input.trigger?(Input::UP)
      window.index -= 2 if (window.index & 2) == 2
    elsif Input.trigger?(Input::DOWN)
      window.index += 2 if (window.index & 2).zero?
    end
    Input.pressed = []
    window.index
  end
end

check(adapter.command_step(0, :DOWN, 4), 3, "Fight down to Run")
check(adapter.command_step(0, :LEFT, 4), 1, "Fight left to Bag")
check(adapter.command_step(0, :RIGHT, 4), 2, "Fight right to Party")
check(adapter.command_step(1, :RIGHT, 4), 3, "Bag right to Run")
check(adapter.command_step(3, :RIGHT, 4), 2, "Run right to Party")
check(adapter.command_step(2, :LEFT, 4), 3, "Party left to Run")
check(adapter.command_step(1, :LEFT, 4), nil, "Bag stays at the left")
check(adapter.command_step(3, :UP, 4), 0, "Run up to Fight")
check(adapter.command_step(3, :DOWN, 4), nil, "Run stays at the foot")
check(adapter.command_step(0, :DOWN, 3), 1, "three commands: down to Bag")
check(adapter.command_step(1, :RIGHT, 3), 2, "three commands: Bag right to Party")

battle = FakeBattleScene.new
adapter.instance_variable_set(:@battle_scene, battle)
adapter.with_context(battle, :command, "command", 0, labels: %w[Luchar Mochila Pokémon Huir], prompt: "¿Qué hará?") do
  check(battle.press(Input::DOWN), 3, "the game's cursor goes down to Run, as on the panel")
  check(battle.press(Input::RIGHT), 2, "then right to Party")
  check(battle.press(Input::LEFT), 3, "back left to Run")
  check(battle.press(Input::LEFT), 1, "and on to Bag")
  check(battle.press(Input::UP), 0, "up to Fight")
  check(battle.press(Input::RIGHT), 2, "Fight right to Party")
end
adapter.with_context(battle, :fight, "fight", 0) do
  battle.window.index = 0
  check(battle.press(Input::DOWN), 2, "other menus keep the game's own moves")
end

# Each Pokémon's first command menu of a turn starts on Fight while the
# companion shows it; within the turn the game keeps its memory (back from the
# Bag, the menu opens on Bag). Essentials opens the menu on @lastCmd, the
# command chosen last time.
class FakeTurnBattle
  attr_accessor :turnCount
  def initialize
    @turnCount = 0
  end
end

class FakeCommandScene < FakeBattleScene
  attr_reader :opened_on
  def initialize
    super
    @lastCmd = [1, 2]
  end

  def pbCommandMenuEx(actor, labels, mode = 0)
    window.index = @lastCmd[actor]
    @opened_on = window.index
    @lastCmd[actor] = @choice || window.index
  end

  def choose(actor, index)
    @choice = index
    pbCommandMenuEx(actor, ["¿Qué hará?", "Luchar", "Mochila", "Pokémon", "Huir"])
    @opened_on
  end
  prepend IndigoAndroid::BattleAdapter::SceneHook
end

turns = FakeTurnBattle.new
menu = FakeCommandScene.new
adapter.begin_battle(menu, turns)
check(menu.choose(0, 1), 0, "the first command menu of a turn opens on Fight")
check(menu.choose(0, 0), 1, "back from the Bag in the same turn, it opens on Bag")
check(menu.choose(1, 3), 0, "the second Pokémon of a double battle also starts on Fight")
turns.turnCount = 1
check(menu.choose(0, 1), 0, "the next turn starts on Fight again")
IndigoAndroid::PartyAdapter.visible = false
turns.turnCount = 2
check(menu.choose(0, 0), 1, "without the companion the game remembers the last command")
IndigoAndroid::PartyAdapter.visible = true
other = FakeCommandScene.new
check(other.choose(0, 0), 1, "a scene that is not this battle's is left alone")
adapter.end_battle(menu)
battle_again = FakeTurnBattle.new
adapter.begin_battle(menu, battle_again)
check(menu.choose(0, 0), 0, "a new battle starts on Fight even on the same turn number")

# INFO: the field, the player's moves against the first opponent and its
# weak points, by a small stand-in type chart (in eighths, as Essentials 20).
module Effectiveness
  NORMAL_EFFECTIVE = 8
  CHART = { [:FIRE, :BUG] => 16, [:FIRE, :GRASS] => 16, [:WATER, :FIRE] => 16, [:NORMAL, :GHOST] => 0,
            [:BUG, :FIRE] => 4, [:GRASS, :BUG] => 4, [:GRASS, :FIRE] => 4, [:FIRE, :FIRE] => 4 }.freeze
  def self.calculate(attack, *targets)
    targets.reduce(8) { |total, target| total * CHART.fetch([attack, target], 8) / 8 }
  end
end
module GameData
  class Type
    Entry = Struct.new(:id, :icon_position, :pseudo_type)
    ALL = %i[NORMAL FIRE WATER GRASS BUG GHOST QMARKS].each_with_index.map { |id, row| Entry.new(id, row, id == :QMARKS) }
    def self.each(&block) = ALL.each(&block)
    def self.try_get(id) = ALL.find { |entry| entry.id == id }
  end
  class Status
    def self.try_get(_id) = nil
  end
end
module IndigoAndroid
  module PartyAdapter
    def self.icon_row(registry, id)
      entry = id.nil? ? nil : registry.try_get(id)
      entry && entry.respond_to?(:icon_position) ? entry.icon_position : nil
    end
  end
end
FakeMove = Struct.new(:id, :name, :type, :pp, :total_pp, :power, :status) do
  def statusMove? = status
end
FakeBattler = Struct.new(:index, :name, :level, :hp, :totalhp, :types, :moves, :down) do
  def pbTypes(_with_extra = false) = types
  def fainted? = down
  def status = :NONE
end
class FakeField
  attr_reader :battlers
  def initialize(battlers)
    @battlers = battlers
  end
end
ember = FakeMove.new(:EMBER, "Ascuas", :FIRE, 20, 25, 40, false)
tackle = FakeMove.new(:SCRATCH, "Arañazo", :NORMAL, 35, 35, 40, false)
growl = FakeMove.new(:GROWL, "Gruñido", :NORMAL, 40, 40, 0, true)
mine = FakeBattler.new(0, "Charmander", 11, 20, 32, [:FIRE], [ember, tackle, growl, nil], false)
wild = FakeBattler.new(1, "Paras", 8, 15, 30, [:BUG, :GRASS], [], false)
adapter.begin_battle(Object.new, FakeField.new([mine, wild]))
field = adapter.info
check(field["player"].map { |fighter| [fighter["name"], fighter["level"], fighter["hp"], fighter["totalHp"], fighter["types"]] },
      [["Charmander", 11, 20, 32, [1]]], "INFO: the player's Pokémon")
check(field["foe"].map { |fighter| [fighter["name"], fighter["hpPercent"], fighter["types"], fighter.key?("hp")] },
      [["Paras", 50, [4, 3], false]], "INFO: the opponent, by percentage only")
check(field["moves"].map { |move| [move["name"], move["quarters"], move["damaging"]] },
      [["Ascuas", 16, true], ["Arañazo", 4, true], ["Gruñido", nil, false]], "INFO: the moves against the opponent")
check(field["matchup"]["weak"], [{ "type" => 1, "times" => 4 }], "INFO: four times weak to fire")
check(field["matchup"]["resist"].sort, [3], "INFO: resists grass")
wild.down = true
check([adapter.info["foe"], adapter.info["moves"][0]["quarters"]], [[], nil], "INFO: no opponent standing")
check(adapter.busy_snapshot(nil)["info"]["player"].length, 1, "INFO travels with the waiting snapshot")

# The damage estimate: the game's formula with stat stages, the same-type
# bonus, the type chart, a burn and the weather, over the random 85-100%.
class DamageMove
  attr_reader :id, :name, :type, :pp, :total_pp, :power
  def initialize(id, name, type, power, special)
    @id, @name, @type, @power, @special = id, name, type, power, special
    @pp = @total_pp = 10
  end

  def statusMove? = false
  def specialMove?(_type = nil) = @special
end
class DamageBattler
  attr_accessor :index, :name, :level, :hp, :totalhp, :types, :moves, :attack, :defense, :spatk, :spdef,
                :stages, :status, :effectiveWeather, :pokemon
  def initialize(index, name, level, hp, totalhp, types, moves = [])
    @index, @name, @level, @hp, @totalhp, @types, @moves = index, name, level, hp, totalhp, types, moves
    @attack = @defense = @spatk = @spdef = 10
    @stages = Hash.new(0)
    @status = :NONE
    @effectiveWeather = :None
  end

  def pbTypes(_with_extra = false) = types
  def pbHasType?(type) = types.include?(type)
  def fainted? = hp <= 0
  def hasActiveAbility?(_ability) = false
end
flame = DamageMove.new(:EMBER, "Ascuas", :FIRE, 40, true)
claw = DamageMove.new(:SCRATCH, "Arañazo", :NORMAL, 40, false)
user = DamageBattler.new(0, "Charmander", 11, 30, 30, [:FIRE], [flame, claw])
user.spatk = 20
user.attack = 22
user.stages[:ATTACK] = 1
user.status = :BURN
foe = DamageBattler.new(1, "Paras", 8, 15, 30, [:BUG, :GRASS])
foe.spdef = 15
foe.defense = 18
adapter.begin_battle(Object.new, FakeField.new([user, foe]))
moves = adapter.info["moves"]
# Ember: 8 base, ×4 by type and ×1.5 same type, 40 to 48 HP of 30; a burn does not touch a special move.
check([moves[0]["damage"], moves[0]["ko"]], [[133, 160], 2], "damage: a sure knock-out")
# Scratch: Attack +1 (×1.5), 10 base, halved by the burn: 4 to 5 HP of 30.
check([moves[1]["damage"], moves[1]["ko"]], [[13, 17], 0], "damage: stages and burn")
user.effectiveWeather = :Rain
check(adapter.info["moves"][0]["damage"], [66, 80], "damage: rain halves fire")
foe.hp = 22
check(adapter.info["moves"][0]["ko"], 1, "damage: a knock-out only with a good roll")
check(adapter.damage_range(DamageMove.new(:LOWKICK, "Patada Baja", :FIGHTING, 1, false), user, foe, :FIGHTING, 4),
      nil, "damage: no estimate when the move decides its power")
check(adapter.damage_range(claw, user, DamageBattler.new(1, "Gastly", 8, 20, 20, [:GHOST]), :NORMAL, 0),
      [0, 0], "damage: none to an immune type")

# The best to send out: the strongest hit on the opponent's types for the
# hardest hit it takes from them, among those who can come in.
PartyMove = Struct.new(:type, :power, :category)
PartyMember = Struct.new(:name, :hp, :totalhp, :types, :moves, :egg) do
  def egg? = egg
end
out = PartyMember.new("Charmander", 0, 30, [:FIRE], [PartyMove.new(:FIRE, 40, 1)], false)
squirtle = PartyMember.new("Squirtle", 25, 30, [:WATER], [PartyMove.new(:WATER, 40, 1)], false)
vulpix = PartyMember.new("Vulpix", 10, 30, [:FIRE], [PartyMove.new(:FIRE, 40, 1), PartyMove.new(:NORMAL, 0, 2)], false)
oddish = PartyMember.new("Oddish", 0, 30, [:GRASS], [PartyMove.new(:GRASS, 40, 1)], false)
user.pokemon = out
adapter.begin_battle(Object.new, FakeField.new([user, foe]))
check(adapter.best_switch([out, squirtle, vulpix, oddish]), 2, "best: fire against a bug and grass")
check(adapter.best_switch([out, squirtle, oddish]), nil, "best: no one to compare with")
twin = PartyMember.new("Squirtle", 30, 30, [:WATER], [PartyMove.new(:WATER, 40, 1)], false)
check(adapter.best_switch([out, squirtle, twin]), nil, "best: none when two are as good")
class PartyOwner
  def initialize(party)
    @party = party
  end
end
owner = PartyOwner.new([out, squirtle, vulpix, oddish])
adapter.with_context(owner, :party, "switch", 0) do
  check(adapter.rows(adapter.context).map { |choice| choice[:art] }, [nil, nil, { "best" => true }, nil],
        "best: marked when switching")
end
adapter.with_context(owner, :party, "item", 0) do
  check(adapter.rows(adapter.context).map { |choice| choice[:art] }.compact, [], "best: not when giving an item")
end

# The last Poké Ball: offered beside the commands when the game would offer
# its quick-ball menu, and thrown as that menu throws it.
module ItemHandlers
  class << self
    attr_accessor :allowed, :asked
    def triggerCanUseInBattle(item, _pokemon, battler, _move, first, _battle, _scene)
      (self.asked ||= []) << [item, battler.index, first]
      allowed
    end
  end
end
class QuickBag
  attr_reader :pockets, :viewed
  def initialize
    @pockets = [nil, [], [], [[:POKEBALL, 5], [:GREATBALL, 2]]]
    @viewed = { 3 => 1 }
  end

  def get_ball_pocket = 3
  def last_viewed_index(pocket) = @viewed[pocket]
  def set_last_viewed_index(pocket, value) = @viewed[pocket] = value
end
class Battle
  class Scene
    COMMAND_BOX = 1
  end
end
class QuickBattle
  attr_reader :battlers, :registered
  attr_accessor :can
  def initialize(battlers)
    @battlers = battlers
    @can = true
  end

  def pbCanUsePokeBall?(_index) = can
  def pbRegisterItem(index, item, target)
    @registered = [index, item, target]
    true
  end
end
class DamageBattler
  attr_accessor :opposing
  def pbDirectOpposing(_ignore_fainted = false) = opposing
end
user.opposing = foe
$bag = QuickBag.new
quick = QuickBattle.new([user, foe])
class QuickScene < FakeBattleScene
  attr_reader :chosen, :windows
  def frame
    Input.update
    IndigoAndroid::BattleAdapter.scene_frame(self, window)
    @chosen = window.index if Input.trigger?(Input::USE)
  end

  def pbShowWindow(kind) = (@windows ||= []) << kind
end
scene = QuickScene.new
adapter.begin_battle(scene, quick)
adapter.instance_variable_set(:@battle_scene, scene)
labels = %w[Luchar Mochila Pokémon Huir]
adapter.with_context(scene, :command, "command", 0, labels: labels, prompt: "¿Qué hará?") do
  scene.frame
  live = adapter.snapshot
  balls = live["options"].last(2)
  check(balls.map { |ball| [ball["label"], ball["detail"], ball["item"], ball["quick"], ball["current"]] },
        [["Poké Ball", "×5", "POKEBALL", true, nil], ["Super Ball", "×2", "GREATBALL", true, true]],
        "quick ball: every ball in the pocket's order, the last thrown current")
  check(live["options"].length, 6, "quick ball: beside the four commands")
  ItemHandlers.allowed = false
  IndigoAndroid::PartyAdapter.requests << ["b1", "Super Ball"]
  scene.frame
  check(IndigoAndroid::PartyAdapter.finished.last, ["b1", "unavailable"], "quick ball: the game says no")
  check([quick.registered, scene.windows], [nil, [1]], "quick ball: nothing thrown, the command box back")
  ItemHandlers.allowed = true
  scene.frame
  IndigoAndroid::PartyAdapter.requests << ["b2", "Poké Ball"]
  scene.frame
  check(quick.registered, [0, :POKEBALL, 1], "quick ball: another ball, registered at the opponent")
  check(ItemHandlers.asked.last, [:POKEBALL, 1, true], "quick ball: checked by the game first")
  check($bag.last_viewed_index(3), 0, "quick ball: remembered as the last one, as the game's menu does")
  scene.frame
  check([scene.chosen, IndigoAndroid::PartyAdapter.finished.last], [1, ["b2", "ok"]], "quick ball: the Bag confirmed")
end
$bag.set_last_viewed_index(3, 7)
adapter.with_context(scene, :command, "command", 0, labels: labels, prompt: "¿Qué hará?") do
  scene.frame
  check(adapter.snapshot["options"].select { |option| option["current"] }.map { |option| option["item"] }, ["POKEBALL"],
        "quick ball: the first one current when the last one is gone")
end
quick.can = false
adapter.with_context(scene, :command, "command", 0, labels: labels, prompt: "¿Qué hará?") do
  scene.frame
  check(adapter.snapshot["options"].length, 4, "quick ball: not where the game would not offer it")
end

# The English edition run in English: the texts the adapter writes itself
# change language with the game; the game's own names come as the game gives them.
module Settings
  LANGUAGES = [["Español", "español"], ["English", "english"]].freeze
end
LanguageSystem = Struct.new(:language)
$PokemonSystem = LanguageSystem.new(0)
check(adapter.busy_snapshot(nil)["prompt"], "Continúa en la pantalla del juego.", "Spanish picked: waiting prompt")
adapter.with_context(owner, :party, "switch", 0) do
  check(adapter.rows(adapter.context)[1][:detail], "PS 25/30", "Spanish picked: HP")
end
$PokemonSystem = LanguageSystem.new(1)
check(adapter.busy_snapshot(nil)["prompt"], "Continue on the game screen.", "English: waiting prompt")
adapter.with_context(owner, :party, "switch", 0) do
  check(adapter.rows(adapter.context)[1][:detail], "HP 25/30", "English: HP")
end
full = adapter::BAG_PAGE_SIZE + 1
crowded = FakeBagScene.new([nil, [], Array.new(full) { [:POTION, 1] }, []], [nil, [], (0...full).to_a, []])
adapter.with_context(crowded, :bag, "item", 0, prompt: "Which item?") do
  crowded.frame
  check(adapter.rows(adapter.context).map { |choice| choice[:label] }.last(2), ["More items", "Medicinas"],
        "English: the next page; pockets keep the game's names")
end
$PokemonSystem = nil

if $failures.zero?
  puts "#{$checks} comprobaciones de la Bolsa, los comandos, el INFO, el daño, el cambio y la Poké Ball del combate correctas"
else
  warn "#{$failures} de #{$checks} comprobaciones fallaron"
  exit 1
end
