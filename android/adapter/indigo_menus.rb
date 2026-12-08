# SPDX-License-Identifier: GPL-3.0-only
# Original panel adapter: read-only data for the companion's own menu screens
# (the Pokémon summary). No game source or assets are included here. Called
# only on the Ruby game thread, from PartyAdapter.sample.
module IndigoAndroid
  module Menus
    # The summary's six statistics, in the order of the game's stat arrays.
    STATS = %i[HP ATTACK DEFENSE SPECIAL_ATTACK SPECIAL_DEFENSE SPEED].freeze
    PICTURE = /\.(?:png|bmp|gif|jpe?g)\z/i

    def self.read(object, method, fallback = nil, *arguments)
      object && object.respond_to?(method) ? object.public_send(method, *arguments) : fallback
    rescue StandardError
      fallback
    end

    def self.text(value, limit = 96)
      PartyAdapter.text(value, limit)
    end

    def self.number(value)
      value.is_a?(Numeric) ? value.to_i : 0
    end

    def self.type_row(id)
      PartyAdapter.icon_row(GameData::Type, id)
    end

    # A picture path the game resolved, kept only when it is a plain file under Graphics/.
    def self.picture(path)
      path = path.to_s.tr("\\", "/")
      path += ".png" unless path.empty? || path.match?(PICTURE)
      return nil if path.empty? || !path.start_with?("Graphics/") || path.split("/").include?("..") ||
                    path.bytesize > 512 || path.include?("\0")
      path
    end

    def self.map_name(id)
      return nil unless id.is_a?(Integer) && id > 0
      name = defined?(pbGetMapNameFromId) ? pbGetMapNameFromId(id) : nil
      name.nil? || name.to_s.empty? ? nil : text(name)
    rescue StandardError
      nil
    end

    def self.date(time)
      return nil unless time.is_a?(Time)
      text(defined?(pbGetDateDisplay) ? pbGetDateDisplay(time) : time.strftime("%d/%m/%y"), 32)
    rescue StandardError
      text(time.strftime("%d/%m/%y"), 32)
    end

    # The Pokémon in party slot +slot+, with everything the game's summary
    # screen shows, read from a copy so that memoizing getters change nothing.
    def self.summary(slot)
      party = defined?($player) && $player ? PartyAdapter.read($player, :party, []) : []
      pokemon = party.is_a?(Array) ? party[slot] : nil
      return nil unless pokemon
      copy = pokemon.dup
      egg = !!read(copy, :egg?, false)
      data = {
        "slot" => slot, "id" => PartyAdapter.member_id(pokemon), "egg" => egg,
        "name" => text(read(copy, :name, "")), "ball" => ball(copy), "sprite" => sprite(copy, egg),
        "memo" => memo(copy, egg)
      }
      return data.merge("eggSteps" => number(read(copy, :steps_to_hatch, 0))) if egg
      data.merge(about(copy)).merge(stats(copy)).merge("moves" => moves(copy))
    rescue StandardError => error
      PartyAdapter.warn_once("summary_error", error.class.name)
      nil
    end

    def self.ball(copy)
      item = GameData::Item.try_get(read(copy, :poke_ball))
      item ? text(item.id, 64) : nil
    rescue StandardError
      nil
    end

    def self.sprite(copy, egg)
      species = read(copy, :species)
      form = read(copy, :form_simple, 0)
      path = if egg
               read(GameData::Species, :egg_sprite_filename, nil, species, form)
             else
               read(GameData::Species, :front_sprite_filename, nil, species, form, read(copy, :gender, 0),
                    !!read(copy, :shiny?, false), !!read(copy, :shadowPokemon?, false))
             end
      path ? picture(path) : nil
    end

    def self.about(copy)
      status = read(copy, :status)
      owner = read(copy, :owner)
      item = read(copy, :item)
      level = number(read(copy, :level, 1))
      growth = read(copy, :growth_rate)
      max_level = defined?(GameData::GrowthRate) ? GameData::GrowthRate.max_level : 100
      exp = number(read(copy, :exp, 0))
      shadow = !!read(copy, :shadowPokemon?, false)
      {
        "species" => text(read(copy, :speciesName, "")), "level" => level,
        "gender" => number(read(copy, :gender, 2)).clamp(0, 2), "shiny" => !!read(copy, :shiny?, false),
        "superShiny" => !!read(copy, :super_shiny?, false),
        "statusIcon" => PartyAdapter.status_icon(copy, status && status != :NONE ? status : nil),
        "pokerusCured" => number(read(copy, :pokerusStage, 0)) == 2,
        "types" => Array(read(copy, :types, [])).first(2).map { |type| type_row(type) },
        "markings" => Array(read(copy, :markings, [])).first(6).map { |mark| number(mark).clamp(0, 2) },
        "shinyLeaf" => number(read(copy, :shiny_leaf, 0)).clamp(0, 6),
        "owner" => owner ? text(read(owner, :name, ""), 64) : "",
        "ownerGender" => owner ? number(read(owner, :gender, 2)) : 2,
        "ownerId" => owner ? number(read(owner, :public_id, 0)) & 0xFFFF : 0,
        "exp" => exp,
        "nextExp" => growth && level < max_level ? [growth.minimum_exp_for_level(level + 1) - exp, 0].max : -1,
        "expFraction" => (read(copy, :exp_fraction, 0.0).to_f * 1000).round.clamp(0, 1000),
        "item" => item ? text(item.name, 64) : nil, "itemId" => item ? text(item.id, 64) : nil,
        "itemText" => item ? text(item.description, 400) : nil,
        "happiness" => number(read(copy, :happiness, 0)).clamp(0, 255),
        "shadow" => shadow, "hideNature" => shadow && number(read(copy, :heartStage, 0)) > 3
      }
    end

    def self.memo(copy, egg)
      method = number(read(copy, :obtain_method, 0))
      met = map_name(read(copy, :obtain_map))
      met ||= read(copy, :obtain_text).to_s.empty? ? nil : text(read(copy, :obtain_text))
      nature = read(copy, :nature)
      {
        "metMap" => met, "metMethod" => method, "metLevel" => number(read(copy, :obtain_level, 0)),
        "metDate" => date(read(copy, :timeReceived)),
        "hatchMap" => map_name(read(copy, :hatched_map)), "hatchDate" => date(read(copy, :timeEggHatched)),
        "nature" => egg || nature.nil? ? nil : text(nature.name, 32)
      }
    end

    def self.stats(copy)
      values = [read(copy, :totalhp, 0), read(copy, :attack, 0), read(copy, :defense, 0),
                read(copy, :spatk, 0), read(copy, :spdef, 0), read(copy, :speed, 0)].map { |value| number(value) }
      base = read(copy, :baseStats, {}) || {}
      iv = read(copy, :iv, {}) || {}
      ev = read(copy, :ev, {}) || {}
      up = down = -1
      nature = read(copy, :nature_for_stats)
      Array(read(nature, :stat_changes, [])).each do |stat, change|
        index = STATS.index(stat)
        next unless index
        up = index if change.to_i > 0
        down = index if change.to_i < 0
      end
      ability = read(copy, :ability)
      hidden = defined?(pbHiddenPower) ? (pbHiddenPower(copy) rescue nil) : nil
      {
        "hp" => number(read(copy, :hp, 0)), "stats" => values,
        "base" => STATS.map { |stat| number(base[stat]) }, "iv" => STATS.map { |stat| number(iv[stat]) },
        "ev" => STATS.map { |stat| number(ev[stat]) }, "natureUp" => up, "natureDown" => down,
        "ability" => ability ? text(ability.name, 64) : nil,
        "abilityText" => ability ? text(ability.description, 400) : nil,
        "hiddenPower" => hidden.is_a?(Array) ? type_row(hidden[0]) : nil
      }
    end

    def self.moves(copy)
      Array(read(copy, :moves, [])).first(4).compact.map do |move|
        power = read(move, :display_damage, nil, copy) || read(move, :display_power, nil, copy) ||
                read(move, :power, 0)
        accuracy = read(move, :display_accuracy, nil, copy) || read(move, :accuracy, 0)
        {
          "name" => text(read(move, :name, ""), 64), "type" => type_row(read(move, :display_type, nil, copy) ||
            read(move, :type)),
          "category" => number(read(move, :display_category, nil, copy) || read(move, :category, 2)).clamp(0, 2),
          "power" => number(power), "accuracy" => number(accuracy),
          "pp" => number(read(move, :pp, 0)), "maxPp" => number(read(move, :total_pp, 0)),
          "text" => text(read(move, :description, ""), 400)
        }
      end
    end
  end
end
