#!/usr/bin/env ruby
# SPDX-License-Identifier: GPL-3.0-only
# Writes synthetic, asset-free fixtures for the Android preparation tests:
# Marshal samples and Añil-shaped bundles transformed by prepare_bundles.rb.
require "digest"
require "fileutils"
require "zlib"
require_relative "prepare_bundles"
require_relative "canonical_digest"

out = ARGV.fetch(0) { abort "Usage: test_fixtures.rb OUTPUT_DIRECTORY" }
FileUtils.mkdir_p(File.join(out, "roundtrip"))

shared = "shared string"
samples = {
  "scalars" => [nil, true, false, 0, 1, -1, 122, 123, -123, -124, 255, 256, -256, 65_535, -65_536,
                2**30 - 1, -2**30, 2**30, -2**30 - 1, 2**40, -2**62, 2**70],
  "strings" => ["", "ascii", "acentos áéí ñ", "binario\xff\x00".b, "x" * 300, :sym, :"símbolo"],
  "links" => [shared, shared, [shared], { shared => shared }, :sym, :sym, :otro, :sym],
  "hash" => { "name" => "Plugin", "version" => "1.0", "requires" => [["Other", "2.0", :optional]],
              :key => { nested: [1, 2, 3] }, "credits" => ["Uno", "Dos"] },
  "default" => Hash.new(7).merge!("a" => 1),
  "float" => [1.5, -0.25, 1e100]
}
samples.each { |name, value| File.binwrite(File.join(out, "roundtrip", name + ".bin"), Marshal.dump(value)) }

def z(text) = Zlib::Deflate.deflate(text)

ui_load = <<~RUBY
  def pbStartLoadScreen
    PokeUpdater.check_for_updates()
    cmd_update = -1
    commands = []
    commands[cmd_update = commands.length] = _INTL("Actualizar") if PokeUpdater.ok?
    case 0
    when cmd_update
      PokeUpdater.validate_game_version_and_update(true)
    when 1
      commands.clear
    end
  end
RUBY
intro = "def intro\n  $DiscordRPC&.start_rich_presence if $DiscordRPC && !$joiplay\n  title\nend\n"
meta = { "name" => "x", "version" => "1.0", "essentials" => ["21.1"], "credits" => ["Autor"] }

# Two editions shaped like the real ones: the Spanish download, with its battle
# AI, and the English translation, without it and with the updater's menu line
# of Multi Save commented out.
editions = {
  "es" => {
    "id" => "es-4.14", "language" => "es", "saveFolder" => "indigo-anil",
    "version" => "4.1.1", "multi" => ui_load.sub("pbStartLoadScreen", "pbMultiSave"),
    "extra" => [["Advanced AI System", meta, [["ai.rb", z("AI = true\n")]]]],
    "requiredPlugins" => ["Advanced AI System"]
  },
  "en" => {
    "id" => "en-4.0.2", "language" => "en", "saveFolder" => "indigo-anil-en",
    "version" => "4.0.2",
    "multi" => ui_load.sub("pbStartLoadScreen", "pbMultiSave")
                     .sub("    commands[cmd_update", "    #commands[cmd_update"),
    "extra" => [["Translation fixes", meta, [["fix.rb", z("FIXED = true\n")]]]],
    "requiredPlugins" => []
  }
}

editions.each do |key, edition|
  base = [
    [11_111_111, "Settings", z("module Settings\n  VERSION = '#{edition["version"]}'\nend\n")],
    [22_222_222, "UI_Load", z(ui_load)],
    [33_333_333, "Main", z("puts 'ok'\n")],
    [44_444_444, "", z("")]
  ]
  plugins = [
    ["Plugin A", meta.merge("name" => "Plugin A"), [["a.rb", z("A = 1\n")]]],
    ["Multi Save", meta.merge("name" => "Multi Save"), [["Multi Save.rb", z(edition["multi"])]]],
    ["Discord Rich Presence API", meta, [["discord.rb", z("DiscordAPI_XP = 1\n")]]],
    ["Pantalla de Título Animada", meta, [["[000] Scripts/Scene Intro.rb", z(intro)], ["b.rb", z("B = 2\n")]]],
    ["Pokemon Essentials Game Updater", meta, [["u.rb", z("PokeUpdater = 1\n")]]]
  ] + edition["extra"]
  base_bytes = Marshal.dump(base)
  plugin_bytes = Marshal.dump(plugins)
  lock = {
    "bundles" => {
      "Data/Scripts.rxdata" => { "sha256" => Digest::SHA256.hexdigest(base_bytes), "entries" => base.length },
      "Data/PluginScripts.rxdata" => { "sha256" => Digest::SHA256.hexdigest(plugin_bytes), "entries" => plugins.length }
    },
    "excludedPlugins" => ["Discord Rich Presence API", "Pokemon Essentials Game Updater"],
    "requiredPlugins" => edition["requiredPlugins"]
  }
  output, = IndigoAnilBundles.transform({ "Data/Scripts.rxdata" => base_bytes, "Data/PluginScripts.rxdata" => plugin_bytes }, lock)
  # The Spanish fixtures stay at the top, where the tests have always read them.
  folder = key == "es" ? out : File.join(out, key)
  FileUtils.mkdir_p(folder)
  File.binwrite(File.join(folder, "Scripts.rxdata"), base_bytes)
  File.binwrite(File.join(folder, "PluginScripts.rxdata"), plugin_bytes)
  File.write(File.join(folder, "lock.properties"), <<~PROPS)
    id=#{edition["id"]}
    language=#{edition["language"]}
    saveFolder=#{edition["saveFolder"]}
    baseSha256=#{lock["bundles"]["Data/Scripts.rxdata"]["sha256"]}
    baseEntries=#{base.length}
    pluginsSha256=#{lock["bundles"]["Data/PluginScripts.rxdata"]["sha256"]}
    pluginEntries=#{plugins.length}
    excludedPlugins=#{lock["excludedPlugins"].join("|")}
    baseOutputCanonicalSha256=#{IndigoCanonicalDigest.digest(output["Data/Scripts.rxdata"], false)}
    pluginsOutputCanonicalSha256=#{IndigoCanonicalDigest.digest(output["Data/PluginScripts.rxdata"], true)}
  PROPS
end
puts "Fixtures written to #{out}"
