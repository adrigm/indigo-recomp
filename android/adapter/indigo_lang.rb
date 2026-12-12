# SPDX-License-Identifier: GPL-3.0-only
# Original adapter for the user's imported game. No game code or assets.
# The language the game runs in, for the few texts the adapters write
# themselves. Añil in Spanish has no choice of language; the English edition
# lists Español and English and keeps the player's choice in $PokemonSystem.
# Its translation is keyed by the Spanish wording, and short words such as
# "Guardar" mean something else there, so the adapters carry both versions
# of their texts instead of passing them through _INTL.
module IndigoAndroid
  module Lang
    # "en" or "es" for the language the game runs in; empty when the game
    # offers no choice (the Spanish edition) or names a language we do not know.
    def self.code
      return "" unless defined?(Settings::LANGUAGES) && defined?($PokemonSystem) && $PokemonSystem
      languages = Settings::LANGUAGES
      return "" unless languages.is_a?(Array) && !languages.empty?
      index = $PokemonSystem.respond_to?(:language) ? $PokemonSystem.language.to_i : 0
      entry = languages[index] || languages[0]
      name(entry.is_a?(Array) ? entry[1] : entry)
    rescue StandardError
      ""
    end

    # The language a message file stem such as "english" or "español" names.
    # Lang.fromGame on the panel reads the same names the same way.
    def self.name(stem)
      text = stem.to_s.dup.force_encoding(Encoding::UTF_8).scrub.strip.downcase
      return "en" if text == "en" || text.start_with?("english")
      return "es" if text == "es" || text.start_with?("espa", "spanish")
      ""
    rescue StandardError
      ""
    end

    def self.english?
      code == "en"
    end

    def self.t(spanish, english)
      english? ? english : spanish
    end
  end
end
