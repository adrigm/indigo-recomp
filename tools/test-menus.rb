# SPDX-License-Identifier: GPL-3.0-only
# Isolated test for the menus adapter: what the panel's summary is told about
# a party member. Every game class here is a small stand-in.
module GameData
  class Registry
    Entry = Struct.new(:id, :name, :icon_position)
    def initialize(entries)
      @entries = entries
    end

    def try_get(id)
      @entries[id]
    end

    def count
      @entries.size
    end
  end
  Type = Registry.new(FIRE: Registry::Entry.new(:FIRE, "Fuego", 9), NORMAL: Registry::Entry.new(:NORMAL, "Normal", 0))
  Status = Registry.new(BURN: Registry::Entry.new(:BURN, "Quemado", 2), A: 1, B: 2, C: 3, D: 4, E: 5)
  class Item
    Entry = Struct.new(:id, :name, :description)
    def self.try_get(id)
      { POKEBALL: Entry.new(:POKEBALL, "Poké Ball", "Una ball."),
        ORANBERRY: Entry.new(:ORANBERRY, "Baya Aranja", "Restaura 10 PS.") }[id]
    end
  end
  class Species
    def self.front_sprite_filename(*) = "Graphics/Pokemon/Front/CHARMANDER"
    def self.egg_sprite_filename(*) = "Graphics/Pokemon/Eggs/000"
  end
  class GrowthRate
    def self.max_level = 100
  end
end

def pbGetMapNameFromId(id) = id == 5 ? "Ruta 1" : ""
def pbHiddenPower(_pokemon) = [:FIRE, 60]

Owner = Struct.new(:name, :gender, :public_id)
Nature = Struct.new(:name, :stat_changes)
Ability = Struct.new(:name, :description)
Growth = Struct.new(:unused) do
  def minimum_exp_for_level(level) = level**3
end

class FakeMove
  def name = "Ascuas"
  def type = :FIRE
  def display_type(_pokemon) = :FIRE
  def display_category(_pokemon) = 1
  def display_damage(_pokemon) = 40
  def display_accuracy(_pokemon) = 100
  def pp = 23
  def total_pp = 25
  def description = "Ataca con llamas."
end

class FakePokemon
  attr_accessor :egg, :level, :item, :reads
  def initialize
    @level = 11
    @reads = 0
  end

  def egg? = !!@egg
  def name = "Prueba"
  def species = :CHARMANDER
  def form_simple = 0
  def gender = 1
  def shiny? = false
  def shadowPokemon? = false
  def speciesName = "Charmander"
  def status = :NONE
  def pokerusStage = 0
  def types = [:FIRE]
  def markings = [0, 1, 0, 3, 0, 0, 0]
  def owner = Owner.new("Rojo", 0, 123_456)
  def growth_rate = Growth.new
  def exp = 1200
  def exp_fraction = 0.4
  def happiness = 70
  def poke_ball = :POKEBALL
  def obtain_method = 0
  def obtain_map = 5
  def obtain_level = 5
  def timeReceived = Time.at(0).utc
  # A getter that memoizes, as some of the game's do: the adapter must read it from a copy.
  def nature
    @nature ||= Nature.new("Firme", [])
  end
  def nature_for_stats = Nature.new("Firme", [[:ATTACK, 10], [:SPECIAL_ATTACK, -10]])
  def totalhp = 33
  def hp = 22
  def attack = 20
  def defense = 15
  def spatk = 18
  def spdef = 16
  def speed = 21
  def baseStats = { HP: 39, ATTACK: 52, DEFENSE: 43, SPECIAL_ATTACK: 60, SPECIAL_DEFENSE: 50, SPEED: 65 }
  def iv = { HP: 31, ATTACK: 0, DEFENSE: 20, SPECIAL_ATTACK: 25, SPECIAL_DEFENSE: 30, SPEED: 10 }
  def ev = { HP: 4, ATTACK: 0, DEFENSE: 0, SPECIAL_ATTACK: 0, SPECIAL_DEFENSE: 252, SPEED: 0 }
  def ability = Ability.new("Mar Llamas", "Potencia sus ataques de fuego.")
  def moves = [FakeMove.new, nil]
  def personalID = 1234
  def steps_to_hatch = 300
end

$player = Struct.new(:party).new([FakePokemon.new, FakePokemon.new.tap { |pokemon| pokemon.egg = true }])
$player.party[0].item = GameData::Item.try_get(:ORANBERRY)

load File.expand_path("../android/adapter/indigo_party.rb", __dir__)
load File.expand_path("../android/adapter/indigo_menus.rb", __dir__)

$passed = 0
def check(actual, expected, what)
  raise "#{what}: expected #{expected.inspect}, got #{actual.inspect}" unless actual == expected
  $passed += 1
end

menus = IndigoAndroid::Menus
summary = menus.summary(0)
check(summary["slot"], 0, "slot")
check(summary["egg"], false, "not an egg")
check([summary["name"], summary["species"], summary["level"], summary["gender"]], ["Prueba", "Charmander", 11, 1],
      "name, species, level, gender")
check(summary["sprite"], "Graphics/Pokemon/Front/CHARMANDER.png", "front sprite with its extension")
check(summary["ball"], "POKEBALL", "ball")
check(summary["types"], [9], "type rows")
check(summary["markings"], [0, 1, 0, 2, 0, 0], "markings: six, clamped")
check([summary["owner"], summary["ownerId"]], ["Rojo", 123_456 & 0xFFFF], "owner and public id")
check([summary["exp"], summary["nextExp"], summary["expFraction"]], [1200, 12**3 - 1200, 400], "experience")
check([summary["item"], summary["itemId"], summary["itemText"]], ["Baya Aranja", "ORANBERRY", "Restaura 10 PS."],
      "held item")
check(summary["memo"], { "metMap" => "Ruta 1", "metMethod" => 0, "metLevel" => 5, "metDate" => "01/01/70",
                         "hatchMap" => nil, "hatchDate" => nil, "nature" => "Firme" }, "trainer memo")
check([summary["hp"], summary["stats"]], [22, [33, 20, 15, 18, 16, 21]], "HP and stats")
check(summary["base"], [39, 52, 43, 60, 50, 65], "base stats in the game's order")
check([summary["iv"], summary["ev"]], [[31, 0, 20, 25, 30, 10], [4, 0, 0, 0, 252, 0]], "IVs and EVs")
check([summary["natureUp"], summary["natureDown"]], [1, 3], "nature arrows")
check([summary["ability"], summary["hiddenPower"]], ["Mar Llamas", 9], "ability and Hidden Power")
check(summary["moves"], [{ "name" => "Ascuas", "type" => 9, "category" => 1, "power" => 40, "accuracy" => 100,
                           "pp" => 23, "maxPp" => 25, "text" => "Ataca con llamas." }], "moves, empty slots left out")
check(summary["hideNature"], false, "nature shown")
check($player.party[0].instance_variable_defined?(:@nature), false, "the party member itself is never written")

egg = menus.summary(1)
check(egg["egg"], true, "egg")
check(egg["sprite"], "Graphics/Pokemon/Eggs/000.png", "egg sprite")
check(egg["eggSteps"], 300, "steps to hatch")
check([egg.key?("stats"), egg.key?("moves"), egg["memo"]["nature"]], [false, false, nil], "an egg tells nothing more")

check(menus.summary(5), nil, "empty slot")
check(menus.picture("Graphics/../secret"), nil, "no path out of Graphics")
check(menus.picture("Audio/SE/x"), nil, "only Graphics")

json = IndigoAndroid::PartyAdapter.json(summary)
check(json.bytesize < 4096, true, "a summary is small")

puts "#{$passed} comprobaciones del resumen correctas"
