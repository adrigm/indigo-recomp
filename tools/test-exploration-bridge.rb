# SPDX-License-Identifier: GPL-3.0-only
# Isolated regression test for the exploration and battle command gate.
module System
  def self.puts(*)
    raise "unexpected recoverable warning"
  end
end
module Android
  class << self
    attr_accessor :wire, :responses, :grant
    def bridge(command, value)
      case command
      when "indigo.explore.take"
        wire, self.wire = self.wire, ""
        wire
      when "indigo.explore.result"
        responses << value
        value.end_with?("|started") ? grant : "ok"
      else
        raise "unexpected bridge method"
      end
    end
  end
end
load File.expand_path("../android/adapter/indigo_lang.rb", __dir__)
load File.expand_path("../android/adapter/indigo_party.rb", __dir__)
load File.expand_path("../android/adapter/indigo_pause_menu.rb", __dir__)
module IndigoAndroid::ExplorationCommands
  class << self
    attr_accessor :state, :executed
    def ready?
      state
    end
    def execute(action, args, player)
      executed << [action, args, player]
      "ok"
    end
  end
end
adapter = IndigoAndroid::PartyAdapter
executor = IndigoAndroid::ExplorationCommands
class << adapter
  attr_accessor :fixture, :fixture_player
  def loaded_player(_scene)
    fixture_player
  end
  def sample(_section)
    fixture
  end
end
def state(ready)
  { "explorationReady" => ready, "party" => [],
    "capabilities" => ["open_bag", "use_item"], "bag" => {"items" => [{"id"=>"POTION","usable"=>true}]} }
end
def check(actual, expected)
  raise "got #{actual.inspect}, expected #{expected.inspect}" unless actual == expected
end
def enqueue(adapter, wire)
  Android.wire = wire
  Android.responses = []
  adapter.read_command
end
adapter.instance_variable_set(:@session_id, "fixture")
adapter.instance_variable_set(:@accepted_revision, 11)
adapter.instance_variable_set(:@selection, ["bag", 0, 0])
adapter.instance_variable_set(:@accepted_state, state(true))
adapter.fixture = state(true)
adapter.fixture_player = Object.new
executor.state = true
executor.executed = []
Android.grant = "ok"

enqueue(adapter, "1|retired|11|open_bag")
check(Android.responses, ["1|stale"])
enqueue(adapter, "2|fixture|10|open_bag")
check(Android.responses, ["2|stale"])
enqueue(adapter, "3|fixture|11|use_item|UNKNOWN")
check(Android.responses, ["3|unavailable"])
enqueue(adapter, "4|fixture|11|arbitrary")
check(Android.responses, ["4|invalid"])
enqueue(adapter, "5|fixture|11|open_map")
check(Android.responses, ["5|unavailable"])
enqueue(adapter, "6|fixture|11|open_bag")
executor.state = false
adapter.drain_command
check(Android.responses, ["6|busy"])
check(executor.executed, [])
executor.state = true
enqueue(adapter, "7|fixture|11|open_bag")
adapter.fixture = state(true).merge("party" => ["changed"])
adapter.drain_command
check(Android.responses, ["7|stale"])
check(executor.executed, [])
adapter.fixture = state(true)
enqueue(adapter, "8|fixture|11|use_item|POTION")
Android.grant = ""
adapter.drain_command
check(Android.responses, ["8|started"])
check(executor.executed, [])
enqueue(adapter, "9|fixture|11|use_item|POTION")
Android.grant = "ok"
2.times { adapter.drain_command }
check(Android.responses, ["9|started", "9|ok"])
check(executor.executed, [["use_item", {"itemId"=>"POTION","memberId"=>nil}, adapter.fixture_player]])
battle = {
  "battleId" => "battle-1", "decisionId" => "decision-2", "turn" => 3, "actorIndex" => 0,
  "canCancel" => false, "options" => [
    { "token" => "move-1", "enabled" => true },
    { "token" => "move-2", "enabled" => false }
  ]
}
adapter.instance_variable_set(:@accepted_state, { "battle" => battle })
enqueue(adapter, "10|fixture|11|battle_choose|battle-1|decision-2|2|0|move-1")
check(Android.responses, ["10|stale"])
enqueue(adapter, "11|fixture|11|battle_choose|battle-1|decision-2|3|1|move-1")
check(Android.responses, ["11|stale"])
enqueue(adapter, "12|fixture|11|battle_choose|battle-1|decision-2|3|0|move-2")
check(Android.responses, ["12|stale"])
enqueue(adapter, "13|fixture|11|battle_cancel|battle-1|decision-2|3|0")
check(Android.responses, ["13|stale"])
enqueue(adapter, "14|fixture|11|battle_choose|battle-1|decision-2|3|0|move-1")
check(adapter.take_battle_choice(battle.merge("decisionId" => "decision-3")), nil)
check(Android.responses, ["14|stale"])
enqueue(adapter, "15|fixture|11|battle_choose|battle-1|decision-2|3|0|move-1")
check(adapter.take_battle_choice(battle), ["15", "move-1"])
check(adapter.take_battle_choice(battle), nil)
check(Android.responses, ["15|started"])
can_cancel = battle.merge("canCancel" => true)
adapter.instance_variable_set(:@accepted_state, { "battle" => can_cancel })
enqueue(adapter, "16|fixture|11|battle_cancel|battle-1|decision-2|3|0")
check(adapter.take_battle_choice(can_cancel), ["16", "cancel"])
check(Android.responses, ["16|started"])
enqueue(adapter, "17|fixture|11|battle_choose|battle-1|decision-2|3|0|move-1")
Android.grant = ""
check(adapter.take_battle_choice(can_cancel), nil)
check(Android.responses, ["17|started"])
menu_state = state(true).merge(
  "capabilities" => ["pause_menu"],
  "menu" => { "entries" => [{ "id" => "party", "label" => "Pokémon" }, { "id" => "bag", "label" => "Bolsa" }],
              "shortcuts" => [{ "id" => "repel", "label" => "Rep. Inf.", "on" => false }] }
)
adapter.instance_variable_set(:@accepted_state, menu_state)
adapter.fixture = menu_state
executor.executed = []
Android.grant = "ok"
enqueue(adapter, "18|fixture|11|pause_menu|pokedex")
check(Android.responses, ["18|unavailable"])
enqueue(adapter, "19|fixture|11|pause_menu")
check(Android.responses, ["19|invalid"])
enqueue(adapter, "20|fixture|11|pause_menu|bag|extra")
check(Android.responses, ["20|invalid"])
enqueue(adapter, "21|fixture|11|pause_menu|repel")
2.times { adapter.drain_command }
check(Android.responses, ["21|started", "21|ok"])
check(executor.executed, [["pause_menu", { "entry" => "repel" }, adapter.fixture_player]])
adapter.instance_variable_set(:@accepted_state, state(true))
adapter.fixture = state(true)
executor.executed = []
enqueue(adapter, "22|fixture|11|open_bag|0")
check(Android.responses, ["22|invalid"])
enqueue(adapter, "23|fixture|11|open_bag|3")
2.times { adapter.drain_command }
check(Android.responses, ["23|started", "23|ok"])
check(executor.executed, [["open_bag", { "pocket" => 3 }, adapter.fixture_player]])
fly_state = state(true).merge(
  "capabilities" => ["fly"],
  "map" => { "regionId" => 0, "fly" => [{ "id" => 3, "x" => 5, "y" => 7, "name" => "Pueblo Paleta" }] }
)
adapter.instance_variable_set(:@accepted_state, fly_state)
adapter.fixture = fly_state
executor.executed = []
enqueue(adapter, "24|fixture|11|fly|4")
check(Android.responses, ["24|unavailable"])
enqueue(adapter, "25|fixture|11|fly|x")
check(Android.responses, ["25|invalid"])
enqueue(adapter, "26|fixture|11|fly|3")
2.times { adapter.drain_command }
check(Android.responses, ["26|started", "26|ok"])
check(executor.executed, [["fly", { "point" => 3 }, adapter.fixture_player]])
puts "26 casos de sesión, revisión, fase, turno, posesión, cancelación, menú, bolsillo, vuelo y ejecución única correctos"
