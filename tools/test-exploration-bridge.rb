# SPDX-License-Identifier: GPL-3.0-only
# Isolated regression test for the exploration command gate.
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
load File.expand_path("../android/m4/src/main/assets/indigo_party.rb", __dir__)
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
puts "9 casos de sesión, revisión, fase, posesión, cancelación y ejecución única correctos"
