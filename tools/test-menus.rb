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

    def each(&block)
      @entries.each_value { |entry| block.call(entry) if entry.is_a?(Entry) }
    end
  end
  Type = Registry.new(FIRE: Registry::Entry.new(:FIRE, "Fuego", 9), NORMAL: Registry::Entry.new(:NORMAL, "Normal", 0),
                      WATER: Registry::Entry.new(:WATER, "Agua", 11))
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

# The game's type chart, as Essentials 21 gives it: a multiplier, 1.0 for normal.
module Effectiveness
  NORMAL_EFFECTIVE_MULTIPLIER = 1.0
  def self.calculate(attack, *defend) = attack == :WATER && defend.include?(:FIRE) ? 2.0 : 1.0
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
$PokemonGlobal = Struct.new(:startTime, :visitedMaps).new(Time.new(2026, 12, 7, 10, 0, 0), { 1 => true, 9 => true })
$game_switches = Array.new(100, false).tap { |switches| switches[50] = true }
$rider_ready = true
def pb_can_fly_pokerider?(show_messages)
  raise "the panel's check shows no messages" if show_messages
  $rider_ready
end
module GameData
  class TownMap
    Region = Struct.new(:point)
    POINTS = [
      [1, 1, "Pueblo Paleta", "", 1, 5, 6, nil],   # visited: a destination
      [2, 1, "Ruta 1", "", nil, nil, nil, nil],     # no destination
      [3, 1, "Ciudad Verde", "", 2, 4, 4, nil],     # never visited
      [4, 1, "Isla Secreta", "", 9, 1, 1, 51],      # its switch is off
      [5, 1, "Meseta", "Liga", 9, 3, 3, 50],        # its switch is on
      [5, 1, "Otra", "Otra cosa", nil, nil, nil, nil], # same square, later: not its name
      [4, 1, "Isla Otra", "", 1, 2, 2, nil],        # behind a first point whose switch is off
      [6, 1, "Sin nombre", "Nada", 1, 7, 7, 0]      # switch 0: no name, no details, no flight
    ].freeze
    def self.try_get(id) = id == 0 ? Region.new(POINTS) : nil
  end
end
$stats = Struct.new(:play_time).new(3 * 3600 + 25 * 60 + 9.5)
$game_variables = Array.new(300, 0).tap { |values| values[234] = 77 }
class Integer
  def to_s_formatted = to_s.reverse.scan(/\d{1,3}/).join(".").reverse
end

require "zlib"
# The compiled plugins, as Essentials stores them: [name, meta, [[path, deflated code]]].
FAKE_SUMMARY_SCRIPT = <<~RUBY
  class PokemonSummary_Scene
    def drawPageTwo
      characteristics = {
        :HP => [_INTL("H0"), _INTL("H1"), _INTL("H2"), _INTL("H3"), _INTL("H4")],
        :ATTACK => [_INTL("A0"), _INTL("A1"), _INTL("A2"), _INTL("A3"), _INTL("A4")],
        :DEFENSE => [_INTL("D0"), _INTL("D1"), _INTL("D2"), _INTL("D3"), _INTL("D4")],
        :SPEED => [_INTL("S0"), _INTL("S1"), _INTL("S2"), _INTL("S3"), _INTL("S4")],
        :SPECIAL_ATTACK => [_INTL("X0"), _INTL("X1"), _INTL("X2"), _INTL("X3"), _INTL("X4")],
        :SPECIAL_DEFENSE => [_INTL("Y0"), _INTL("Y1"), _INTL("Y2"), _INTL("Y3"), _INTL("Y4")]
      }
    end
  end
RUBY
def load_data(path)
  raise "unexpected #{path}" unless path == "Data/PluginScripts.rxdata"
  [["Other", {}, [["a.rb", Zlib::Deflate.deflate("x = 1")]]],
   ["[SV] Summary Screen", {}, [["b.rb", Zlib::Deflate.deflate(FAKE_SUMMARY_SCRIPT)]]]]
end
def _INTL(text) = "es:#{text}"

load File.expand_path("../android/adapter/indigo_lang.rb", __dir__)
load File.expand_path("../android/adapter/indigo_party.rb", __dir__)
load File.expand_path("../android/adapter/indigo_menus.rb", __dir__)
load File.expand_path("../android/adapter/indigo_exploration.rb", __dir__)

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
                         "hatchMap" => nil, "hatchDate" => nil, "nature" => "Firme",
                         "characteristic" => "es:H1" }, "trainer memo")
check([summary["hp"], summary["stats"]], [22, [33, 20, 15, 18, 16, 21]], "HP and stats")
check(summary["base"], [39, 52, 43, 60, 50, 65], "base stats in the game's order")
check([summary["iv"], summary["ev"]], [[31, 0, 20, 25, 30, 10], [4, 0, 0, 0, 252, 0]], "IVs and EVs")
check([summary["natureUp"], summary["natureDown"]], [1, 3], "nature arrows")
check([summary["ability"], summary["hiddenPower"]], ["Mar Llamas", 9], "ability and Hidden Power")
check(summary["moves"], [{ "name" => "Ascuas", "type" => 9, "category" => 1, "power" => 40, "accuracy" => 100,
                           "pp" => 23, "maxPp" => 25, "text" => "Ataca con llamas." }], "moves, empty slots left out")
check(summary["hideNature"], false, "nature shown")
check($player.party[0].instance_variable_defined?(:@nature), false, "the party member itself is never written")

# personalID 1234 % 6 = 4: the walk starts at Sp. Atk (25), then Sp. Def (30) is higher, then HP (31).
check(menus.characteristic(FakePokemon.new), "es:H1", "the highest IV, 31 % 5 = 1")
tie = FakePokemon.new
def tie.iv = { HP: 30, ATTACK: 0, DEFENSE: 0, SPECIAL_ATTACK: 0, SPECIAL_DEFENSE: 30, SPEED: 0 }
check(menus.characteristic(tie), "es:Y0", "on a tie the first from personalID % 6 stays")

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
check(summary["weak"], [{ "type" => 11, "times" => 2 }], "weaknesses by the game's type chart")

trainer = menus.trainer
check([trainer["money"], trainer["seconds"], trainer["badgeCount"]], ["12.345", 12_309, 2], "trainer for Inicio")
check(trainer["badges"], [true, true, false, false, false, false, false, false], "Inicio's badges")
check([trainer["seen"], trainer["owned"]], [$player.pokedex.seen_count, $player.pokedex.owned_count], "Inicio's Pokédex")
check(IndigoAndroid::PartyAdapter.json(trainer).bytesize < 512, true, "the trainer is small")

card = menus.card
check([card["name"], card["id"], card["money"], card["points"]], ["Rojo", 4567, "12.345", 77], "card front")
check([card["badgeCount"], card["badges"]], [2, [true, true, false, false, false, false, false, false]], "badges")
check([card["seconds"], card["start"]], [12_309, "dic 7, 2026"], "play time and start")
check(card["sprite"], "Graphics/Trainers/POKEMONTRAINER_Red.png", "player sprite")
check([card["stars"], card["fullName"], card["fame"], card["online"]],
      [0, "Rojo", nil, { "wins" => 0, "losses" => 0, "trades" => 0 }], "a plain card's back")
$player.define_singleton_method(:stars) { 2 }
$player.define_singleton_method(:fullname2) { "Campeón Rojo" }
$player.define_singleton_method(:halloffame) { [Time.new(2026, 12, 8, 1, 2, 3), 7 * 3600 + 5 * 60 + 59] }
$player.define_singleton_method(:online_stats) { { battles_wins: 3, battles_lost: 1 } }
back = menus.card
check([back["stars"], back["fullName"], back["fame"], back["online"]],
      [2, "Campeón Rojo", { "date" => "dic 8, 2026", "time" => "07:05" },
       { "wins" => 3, "losses" => 1, "trades" => 0 }], "the card's back: stars, title, Hall of Fame, online")
%i[stars fullname2 halloffame online_stats].each { |name| $player.singleton_class.send(:remove_method, name) }
module Graphics
  def self.frame_count = 40 * 3600
  def self.frame_rate = 40
end
check(menus.card["seconds"], 3600, "the card counts frames as the game's card does")
Object.send(:remove_const, :Graphics)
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
                   "sprite" => "Graphics/Pokemon/Front/BULBASAUR.png", "owned" => false, "filter" => "fa" },
      "a species only seen shows no data")
check(menus.dex_entry(0, 1), nil, "an unseen species shows nothing")
owned = menus.dex_entry(0, 2)
check([owned["category"], owned["height"], owned["weight"], owned["text"]], ["Lagartija", 6, 85, "Llama en la cola."],
      "a species caught")
check([owned["types"], owned["footprint"]], [[9], "Graphics/Pokemon/Footprints/CHARMANDER.png"], "types and footprint")
$player.pokedex.seen << :SQUIRTLE
check(menus.dex_page(0, 0)["count"], 4, "a new species seen lengthens the list")

# The list's filters: caught, not caught, not seen, a type (of caught species,
# as the game's search) and an initial (of seen species).
numbers = ->(filter) { menus.dex_page(0, 0, filter)["rows"].map { |row| row["number"] } }
check([numbers.("fo"), numbers.("fu"), numbers.("fn")], [[3], [1, 2, 4], [2]], "caught, not caught, not seen")
check([numbers.("fat9"), numbers.("fat11"), numbers.("fals"), numbers.("fulb")], [[3], [], [4], [1]],
      "by type, by initial, and both with a status")
filtered = menus.dex_page(0, 0, "fo")
check([filtered["count"], filtered["filter"], filtered["seen"], filtered["owned"]], [1, "fo", 3, 1],
      "a filtered list keeps the Pokédex's counts")
check([menus.dex_page(0, 0, "f; rm")["filter"], menus.dex_page(0, 0, "fa")["count"]], ["fa", 4],
      "an unknown filter is ignored")
check(menus.dex_page(0, 0)["types"], [{ "row" => 9, "name" => "Fuego" }, { "row" => 0, "name" => "Normal" },
                                      { "row" => 11, "name" => "Agua" }], "the types to filter by")
check([menus.dex_entry(0, 0, "fo")["name"], menus.dex_entry(0, 0, "fo")["number"], menus.dex_entry(0, 0, "fo")["filter"]],
      ["Charmander", 3, "fo"], "an entry is found by its row in the filtered list")
check(menus.dex_entry(0, 1, "fo"), nil, "past the filtered list")
$player.has_pokedex = false
check([menus.trainer["seen"], menus.trainer["owned"]], [nil, nil], "no Pokédex counts before the Pokédex")
check([menus.dex_menu, menus.dex_page(0, 0)], [nil, nil], "no Pokédex yet")

exploration = IndigoAndroid::Exploration
check(exploration.fly_points(0), [{ "id" => 0, "x" => 1, "y" => 1, "name" => "Pueblo Paleta", "details" => nil },
                                  { "id" => 4, "x" => 5, "y" => 1, "name" => "Meseta", "details" => "Liga" }],
      "fly destinations: visited, with a destination and their switch on, named as the map names their square")
check([exploration.fly_destination(0, 4), exploration.fly_destination(0, 2), exploration.fly_destination(0, 99)],
      [[9, 3, 3], nil, nil], "where a point takes the player")
check(exploration.fly_points(7), [], "another region")
check(exploration.fly_destination(0, 6), nil, "only a square's first point counts")
region = GameData::TownMap.try_get(0)
check([exploration.town_map_names(region, 4, 1), exploration.town_map_names(region, 5, 1),
       exploration.town_map_names(region, 6, 1)],
      [["Isla Secreta", nil], %w[Meseta Liga], [nil, nil]],
      "a square's name shows unless its switch is not real; its details only while the switch is on")
$rider_ready = false
check([exploration.fly_points(0), exploration.fly_destination(0, 0)], [[], nil], "no flying when the Pokérider cannot")

# Wild Pokémon, by the game's encounter tables: the current map's, as the
# encounter list shows them, and a species' places for the Pokédex.
module GameData
  class Species
    Wild = Struct.new(:id, :species, :form, :name)
    WILD = { PIDGEY: Wild.new(:PIDGEY, :PIDGEY, 0, "Pidgey"), RATTATA: Wild.new(:RATTATA, :RATTATA, 0, "Rattata"),
             RATTATA_1: Wild.new(:RATTATA_1, :RATTATA, 1, "Rattata"), MAGIKARP: Wild.new(:MAGIKARP, :MAGIKARP, 0, "Magikarp"),
             CHARMANDER: Wild.new(:CHARMANDER, :CHARMANDER, 0, "Charmander") }.freeze
    def self.try_get(id) = WILD[id]
    def self.icon_filename(species, form = 0, *) = "Graphics/Pokemon/Icons/#{species}#{form.positive? ? "_#{form}" : ""}.png"
  end
  class Encounter
    Data = Struct.new(:map, :version, :types)
    ALL = [
      Data.new(5, 0, { Land: [[30, :PIDGEY, 2, 4], [40, :RATTATA, 2, 3], [20, :RATTATA_1, 3, 3], [10, :CHARMANDER, 5, 5]],
                       OldRod: [[100, :MAGIKARP, 5, 5]], GoodRod: [[60, :MAGIKARP, 10, 10]],
                       LandClassic: [[100, :CHARMANDER, 3, 3]] }),
      Data.new(9, 0, { Land: [[50, :PIDGEY, 3, 5]], Water: [[100, :MAGIKARP, 10, 20]] }),
      Data.new(12, 0, { Land: [[100, :PIDGEY, 9, 9]] }),
      Data.new(14, 0, { Land: [[100, :PIDGEY, 9, 9]] })
    ].freeze
    def self.get(map, version = 0) = ALL.find { |data| data.map == map && data.version == version }
    def self.each_of_version(version = 0, &block) = ALL.select { |data| data.version == version }.each(&block)
  end
  class MapMetadata
    Meta = Struct.new(:real_name, :flags) do
      def has_flag?(flag) = flags.include?(flag)
    end
    NAMES = { 5 => Meta.new("Ruta 1", []), 9 => Meta.new("Ruta \\PN", []), 12 => Meta.new("Cueva Oculta", []),
              14 => Meta.new("Zona Secreta", ["HideEncountersInPokedex"]) }.freeze
    def self.try_get(id) = NAMES[id]
  end
end
USER_DEFINED_NAMES = { Land: "Hierba", OldRod: "Pescando", GoodRod: "Pescando", Water: "Surfeando",
                       LandClassic: "Hierba" }.freeze
MODO_CLASICO = 64
class Scene_Map; end unless defined?(Scene_Map)
$scene = Scene_Map.new
$game_map = Struct.new(:map_id).new(5)
$PokemonGlobal.define_singleton_method(:encounter_version) { 0 }
$player.define_singleton_method(:seen?) { |species| pokedex.seen?(species) }
$player.define_singleton_method(:owned?) { |species| pokedex.owned?(species) }
$player.has_pokedex = true
$player.pokedex.seen << :RATTATA
route = exploration.route_encounters
check(route.map { |group| group["method"] }, %w[Hierba Pescando], "how they are met, both rods as one")
check(route[0]["species"], [
  { "seen" => true, "owned" => false, "icon" => "Graphics/Pokemon/Icons/RATTATA.png", "name" => "Rattata" },
  { "seen" => false, "owned" => false, "icon" => "Graphics/Pokemon/Icons/PIDGEY.png" },
  { "seen" => true, "owned" => false, "icon" => "Graphics/Pokemon/Icons/RATTATA_1.png", "name" => "Rattata" },
  { "seen" => true, "owned" => true, "icon" => "Graphics/Pokemon/Icons/CHARMANDER.png", "name" => "Charmander" }
], "commonest first, each form once, unseen ones without a name")
check(route[1]["species"].length, 1, "a species met with two rods is listed once")
$game_switches[64] = true
check(exploration.route_encounters.map { |group| [group["method"], group["species"].length] }, [["Hierba", 1]],
      "classic mode reads only the classic tables")
$game_switches[64] = false
$game_map.map_id = 77
check(exploration.route_encounters, [], "a map without wild Pokémon")
check(exploration.species_areas(:PIDGEY), { "places" => [{ "name" => "Ruta Rojo", "methods" => ["Hierba"] }],
                                            "unvisited" => 2 },
      "places not visited are only counted; maps hidden from the Pokédex are left out")
$PokemonGlobal.visitedMaps[5] = true
$PokemonGlobal.visitedMaps[12] = true
check(exploration.species_areas(:PIDGEY), { "places" => [{ "name" => "Ruta 1", "methods" => ["Hierba"] },
                                                          { "name" => "Ruta Rojo", "methods" => ["Hierba"] },
                                                          { "name" => "Cueva Oculta", "methods" => ["Hierba"] }],
                                            "unvisited" => 0 },
      "a species' places in map order, with the player's name put in")
check(exploration.species_areas(:MAGIKARP)["places"].map { |place| place["methods"] }, [["Pescando"], ["Surfeando"]],
      "how it is met in each place")
check(exploration.species_areas(:SQUIRTLE), { "places" => [], "unvisited" => 0 }, "a species with no wild place")

# The Nuzlocke challenge, as the rulebook lists it.
check(menus.challenge, { "active" => false, "rules" => [] }, "no challenge without the plugin")
module ChallengeModes
  RULES = {
    PERMAFAINT: { desc: "Regla A" }, MODOVIDAS: { desc: "Regla vidas" },
    GAME_OVER_WHITEOUT: { desc: "Regla derrota" }, MODOASISTIDO: { desc: "Regla asistida" }
  }.freeze
  class << self
    attr_accessor :running, :chosen
  end
  def self.on?(rule = nil) = running && (rule.nil? || rules.include?(rule))
  def self.queued? = chosen
  def self.rules = %i[PERMAFAINT MODOVIDAS GAME_OVER_WHITEOUT MODOASISTIDO]
end
$PokemonGlobal.define_singleton_method(:sacred_ash_count) { 0 }
$PokemonGlobal.define_singleton_method(:challenge_lives) { 7 }
$PokemonGlobal.define_singleton_method(:max_party_size) { 5 }
check(menus.challenge, { "active" => false, "rules" => [] }, "no challenge until it is chosen")
ChallengeModes.chosen = true
check(menus.challenge, { "active" => true, "rules" => [{ "id" => "PERMAFAINT", "text" => "es:Regla A" },
                                     { "id" => "MODOVIDAS", "text" => nil },
                                     { "id" => "MODOASISTIDO", "text" => "es:Regla asistida" }],
                         "lives" => 7, "revives" => 0, "maxParty" => 5, "started" => false },
      "rules in order, without the whiteout rule, the lives rule's text only with resurrections")
ChallengeModes.running = true
$PokemonGlobal.define_singleton_method(:sacred_ash_count) { 3 }
check([menus.challenge["rules"][1]["text"], menus.challenge["revives"], menus.challenge["started"]],
      ["es:Regla vidas", 3, true], "with resurrections the lives rule is described")

# Reordering the party: the game's own swap on a scene that draws nothing.
load File.expand_path("../android/adapter/indigo_exploration_commands.rb", __dir__)
$swaps = []
$followers = 0
class PokemonParty_Scene; end
class PokemonPartyScreen
  def initialize(scene, party)
    @scene = scene
    @party = party
  end

  def pbSwitch(a, b)
    return if a == b
    @scene.pbSwitchBegin(a, b)
    @party[a], @party[b] = @party[b], @party[a]
    @scene.pbSwitchEnd(a, b)
    $swaps << [a, b]
  end
end
module FollowingPkmn
  def self.refresh(animate) = $followers += animate ? 10 : 1
end
def pbFadeOutIn = raise("the reorder must not fade")
team = Struct.new(:party).new([FakePokemon.new, FakePokemon.new, FakePokemon.new])
ids = team.party.map { |pokemon| IndigoAndroid::PartyAdapter.member_id(pokemon) }
commands = IndigoAndroid::ExplorationCommands
check(commands.reorder_party({ "memberIds" => [ids[2], ids[0], ids[1]] }, team), "ok", "a reorder applies")
check(team.party.map { |pokemon| IndigoAndroid::PartyAdapter.member_id(pokemon) }, [ids[2], ids[0], ids[1]],
      "the party is in the new order, in the same array")
check([$swaps.length, $followers], [2, 1], "two native swaps, then one refresh of the following Pokémon")
check(commands.reorder_party({ "memberIds" => [ids[2], ids[0], ids[1]] }, team), "no_effect", "same order")
check(commands.reorder_party({ "memberIds" => [ids[0], ids[0], ids[1]] }, team), "invalid", "not a permutation")

puts "#{$passed} comprobaciones del resumen, la tarjeta, la Pokédex y sus filtros, el vuelo, los Pokémon salvajes, el desafío y el orden del equipo correctas"
