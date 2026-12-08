# SPDX-License-Identifier: GPL-3.0-only
# Isolated test for the Bag in battle: the choices the panel is given (items
# with their pictures, then one choice per pocket) and how a pocket asked for
# by the panel is reached with LEFT and RIGHT, one press a frame, as the
# player would. The Bag here is a stand-in that moves between pockets the way
# Añil's does.

module Input
  USE = 13
  BACK = 12
  LEFT = 14
  RIGHT = 16
  ACTION = 17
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
              XATTACK: "Ataque X", REPEL: "Repelente" }.freeze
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
    end
  end
end
IndigoAndroid::PartyAdapter.requests = []
IndigoAndroid::PartyAdapter.finished = []

load File.expand_path("../android/adapter/indigo_battle.rb", __dir__)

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
    IndigoAndroid::BattleAdapter.clear_edge
    IndigoAndroid::BattleAdapter.family_frame(self)
    last = @pockets.length - 1
    [[Input::LEFT, -1], [Input::RIGHT, 1]].each do |key, step|
      next unless IndigoAndroid::BattleAdapter.input_trigger(key)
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

if $failures.zero?
  puts "#{$checks} comprobaciones de la Bolsa en combate correctas"
else
  warn "#{$failures} de #{$checks} comprobaciones fallaron"
  exit 1
end
