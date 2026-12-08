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
    Form = Struct.new(:id, :name, :category, :height, :weight, :pokedex_entry, :types)
    FORMS = {
      BULBASAUR: Form.new(:BULBASAUR, "Bulbasaur", "Semilla", 7, 69, "Una semilla en el lomo.", [:GRASS, :POISON]),
      IVYSAUR: Form.new(:IVYSAUR, "Ivysaur", "Semilla", 10, 130, "Crece.", [:GRASS, :POISON]),
      CHARMANDER: Form.new(:CHARMANDER, "Charmander", "Lagartija", 6, 85, "Llama en la cola.", [:FIRE, :FIRE]),
      SQUIRTLE: Form.new(:SQUIRTLE, "Squirtle", "Tortuguita", 5, 90, "Agua.", [:WATER])
    }.freeze
    def self.front_sprite_filename(species = :CHARMANDER, *) = "Graphics/Pokemon/Front/#{species}"
    def self.egg_sprite_filename(*) = "Graphics/Pokemon/Eggs/000"
    def self.footprint_filename(species, _form = 0) = "Graphics/Pokemon/Footprints/#{species}"
    def self.get_species_form(species, _form) = FORMS.fetch(species)
    def self.each_species(&block) = FORMS.each_value(&block)
  end
  class TrainerType
    def self.player_front_sprite_filename(type) = "Graphics/Trainers/#{type}"
  end
  class GrowthRate
    def self.max_level = 100
  end
end

module Settings
  DEXES_WITH_OFFSETS = [1].freeze
  def self.pokedex_names = [["Kanto", 0], "Johto", "Nacional"]
end

def pbAllRegionalSpecies(index) = { 0 => [:BULBASAUR, :IVYSAUR, :CHARMANDER, :SQUIRTLE], 1 => [:SQUIRTLE, :BULBASAUR] }[index]
def pbGetRegionalDexLength(index) = index.negative? ? 4 : pbAllRegionalSpecies(index).size
def pbGetAbbrevMonthName(month) = %w[- ene feb mar abr may jun jul ago sep oct nov dic][month]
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

class FakePokedex
  attr_accessor :seen, :owned, :writes
  def initialize
    @seen = %i[BULBASAUR CHARMANDER]
    @owned = %i[CHARMANDER]
  end

  def accessible_dexes = [0, 1, -1]
  def dexes_count = 3
  def seen?(species) = @seen.include?(species)
  def owned?(species) = @owned.include?(species)
  def last_form_seen(_species) = [1, 0, true]
  def seen_count(dex = -1) = dex == 1 ? 1 : @seen.size
  def owned_count(_dex = -1) = @owned.size
end

FakePlayer = Struct.new(:party, :name, :public_ID, :money, :badges, :trainer_type, :pokedex, :has_pokedex) do
  def badge_count = badges.count(true)
end
$player = FakePlayer.new([FakePokemon.new, FakePokemon.new.tap { |pokemon| pokemon.egg = true }], "Rojo", 4567,
                         12_345, [true, true, false], :POKEMONTRAINER_Red, FakePokedex.new, true)
$player.party[0].item = GameData::Item.try_get(:ORANBERRY)
$PokemonGlobal = Struct.new(:startTime).new(Time.new(2026, 12, 7, 10, 0, 0))
$stats = Struct.new(:play_time).new(3 * 3600 + 25 * 60 + 9.5)
$game_variables = Array.new(300, 0).tap { |values| values[234] = 77 }
class Integer
  def to_s_formatted = to_s.reverse.scan(/\d{1,3}/).join(".").reverse
end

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

card = menus.card
check([card["name"], card["id"], card["money"], card["points"]], ["Rojo", 4567, "12.345", 77], "card front")
check([card["badgeCount"], card["badges"]], [2, [true, true, false, false, false, false, false, false]], "badges")
check([card["seconds"], card["start"]], [12_309, "dic 7, 2026"], "play time and start")
check(card["sprite"], "Graphics/Trainers/POKEMONTRAINER_Red.png", "player sprite")
$PokemonGlobal.startTime = nil
check(menus.card["start"], nil, "no start date is left unset, not written")
check($PokemonGlobal.startTime, nil, "the start date stays unset")

check(menus.dex_menu, [{ "dex" => 0, "name" => "Kanto", "total" => 4, "seen" => 2, "owned" => 1 },
                       { "dex" => 1, "name" => "Johto", "total" => 2, "seen" => 1, "owned" => 1 },
                       { "dex" => -1, "name" => "Nacional", "total" => 4, "seen" => 2, "owned" => 1 }],
      "the choice of Pokédex")
kanto = menus.dex_page(0, 0)
check([kanto["name"], kanto["count"], kanto["start"], kanto["seen"], kanto["owned"]], ["Kanto", 3, 0, 2, 1],
      "the list ends at the last species seen")
check(kanto["rows"][0], { "number" => 1, "seen" => true, "owned" => false, "name" => "Bulbasaur",
                          "sprite" => "Graphics/Pokemon/Front/BULBASAUR.png" }, "a species seen")
check(kanto["rows"][1], { "number" => 2, "seen" => false, "owned" => false }, "an unseen species gives its number only")
check(kanto["rows"][2]["owned"], true, "a species caught")
johto = menus.dex_page(1, 0)
check(johto["rows"].map { |row| row["number"] }, [1], "an unseen number 0 is left out of a Pokédex with offsets")
check(menus.dex_page(5, 0), nil, "a Pokédex that is not unlocked")
check(menus.dex_page(-1, 9)["start"], 2, "a start past the end")
check(menus.dex_page(0, 1)["rows"].map { |row| row["number"] }, [2, 3], "rows from a start")

seen_only = menus.dex_entry(0, 0)
check(seen_only, { "dex" => 0, "position" => 0, "number" => 1, "name" => "Bulbasaur",
                   "sprite" => "Graphics/Pokemon/Front/BULBASAUR.png", "owned" => false },
      "a species only seen shows no data")
check(menus.dex_entry(0, 1), nil, "an unseen species shows nothing")
owned = menus.dex_entry(0, 2)
check([owned["category"], owned["height"], owned["weight"], owned["text"]], ["Lagartija", 6, 85, "Llama en la cola."],
      "a species caught")
check([owned["types"], owned["footprint"]], [[9], "Graphics/Pokemon/Footprints/CHARMANDER.png"], "types and footprint")
$player.pokedex.seen << :SQUIRTLE
check(menus.dex_page(0, 0)["count"], 4, "a new species seen lengthens the list")
$player.has_pokedex = false
check([menus.dex_menu, menus.dex_page(0, 0)], [nil, nil], "no Pokédex yet")

puts "#{$passed} comprobaciones del resumen, la tarjeta y la Pokédex correctas"
