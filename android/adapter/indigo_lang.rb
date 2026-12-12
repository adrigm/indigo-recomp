# SPDX-License-Identifier: GPL-3.0-only
# Original adapter for the user's imported game. No game code or assets.
# The languages behind the few texts the adapters write themselves. Añil in
# Spanish has no choice of language; the English edition lists Español and
# English and keeps the player's choice in $PokemonSystem. Its translation is
# keyed by the Spanish wording, and short words such as "Guardar" mean
# something else there, so the adapters carry both versions of their texts
# instead of passing them through _INTL.
#
# Two languages count: the game's, for what the game itself shows (game_t),
# and the app's, for what the bottom-screen panel shows (t). The app follows
# the game unless the player fixed its language in Ajustes.
module IndigoAndroid
  module Lang
    # How long the app's language is trusted before asking again, in seconds.
    REFRESH = 1.0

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

    # "en" or "es": the language the app settled on (Lang.code in Java), or
    # the game's when the app cannot be asked.
    def self.app_code
      now = Process.clock_gettime(Process::CLOCK_MONOTONIC)
      if @asked_at.nil? || now - @asked_at >= REFRESH
        @asked_at = now
        answer = defined?(Android) && Android.respond_to?(:bridge) ? Android.bridge("indigo.language", "").to_s : ""
        @app = %w[en es].include?(answer) ? answer : nil
      end
      @app || game_code
    rescue StandardError
      @app = nil
      game_code
    end

    # Forgets the app's answer, so the next text asks again.
    def self.forget
      @asked_at = nil
      @app = nil
    end

    def self.game_code
      code == "en" ? "en" : "es"
    end

    def self.english?
      app_code == "en"
    end

    # A text the panel shows, in the app's language.
    def self.t(spanish, english)
      english? ? english : spanish
    end

    # A text the game shows itself, in the game's language.
    def self.game_t(spanish, english)
      game_code == "en" ? english : spanish
    end
  end
end
