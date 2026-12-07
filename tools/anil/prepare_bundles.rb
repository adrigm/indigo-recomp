#!/usr/bin/env ruby
# SPDX-License-Identifier: GPL-3.0-only
# Compatibility transform for files supplied by the user. Contains no game code.
# Never evaluates game scripts, reads loose plugin sources, or modifies the input.
require "digest"
require "json"
require "optparse"
require "zlib"

module IndigoAnilBundles
  BASE = "Data/Scripts.rxdata"
  PLUGINS = "Data/PluginScripts.rxdata"
  REPORT = "indigo-bundle-report.json"

  def self.fail!(message)
    raise ArgumentError, message
  end

  def self.inside?(path, directory)
    # Identity-based ancestry also handles case-insensitive Windows volumes
    # exposed through WSL and alternative spellings of the same directory.
    cursor = File.realpath(path)
    loop do
      return true if File.identical?(cursor, directory)
      parent = File.dirname(cursor)
      return false if parent == cursor
      cursor = parent
    end
  end

  def self.script_entry?(entry)
    entry.is_a?(Array) && entry.length == 3 && entry[0].is_a?(Integer) &&
      entry[1].is_a?(String) && entry[2].is_a?(String)
  end

  def self.plugin_entry?(entry)
    entry.is_a?(Array) && entry.length == 3 && entry[0].is_a?(String) &&
      entry[1].is_a?(Hash) && entry[2].is_a?(Array) && entry[2].all? { |script|
        script.is_a?(Array) && script.length == 2 && script.all? { |part| part.is_a?(String) }
      }
  end

  def self.remove_lines(code, patterns, identifier)
    lines = code.lines
    patterns.each do |pattern|
      matches = lines.count { |line| pattern.match?(line) }
      fail!("Expected exactly one #{identifier} patch anchor, found #{matches}.") unless matches == 1
      lines = lines.reject { |line| pattern.match?(line) }
    end
    result = lines.join
    # Compile only; never execute the user's code. Host and target use Ruby 3.1.
    RubyVM::InstructionSequence.compile(result, identifier)
    result
  end

  def self.remove_updater(code, identifier)
    remove_lines(code, [
      /^\s*PokeUpdater\.check_for_updates\(\).*$/,
      /^\s*cmd_update\s*=\s*-1\s*$/,
      /^\s*commands\[cmd_update\s*=\s*commands\.length\].*PokeUpdater.*$/,
      /^\s*when cmd_update\s*$/,
      /^\s*PokeUpdater\.validate_game_version_and_update\(true\).*$/
    ], identifier)
  end

  def self.unique(entries, name)
    found = entries.select { |entry| entry[0] == name }
    fail!("Expected one plugin: #{name}.") unless found.length == 1
    found.first
  end

  def self.assert_no_integrations(base, plugins)
    codes = base.map { |entry| Zlib::Inflate.inflate(entry[2]) }
    codes.concat(plugins.flat_map { |entry| entry[2].map { |script| Zlib::Inflate.inflate(script[1]) } })
    forbidden = /PokeUpdater|\$DiscordRPC|DiscordAPI_XP|DiscordAPI\.new|\bcmd_update\b/
    fail!("Desktop integration reference remains in an executable bundle.") if codes.any? { |code| forbidden.match?(code) }
  end

  def self.transform(input, lock)
    # Exact hashes are verified before Marshal.load, whose input is not a
    # general-purpose interchange format for arbitrary untrusted objects.
    base = Marshal.load(input.fetch(BASE))
    plugins = Marshal.load(input.fetch(PLUGINS))
    fail!("Unexpected base script structure.") unless base.is_a?(Array) && base.all? { |entry| script_entry?(entry) }
    fail!("Unexpected plugin structure.") unless plugins.is_a?(Array) && plugins.all? { |entry| plugin_entry?(entry) }
    fail!("Base entry count changed.") unless base.length == lock["bundles"][BASE]["entries"]
    fail!("Plugin entry count changed.") unless plugins.length == lock["bundles"][PLUGINS]["entries"]
    original_base = Marshal.load(input.fetch(BASE))
    original_plugins = Marshal.load(input.fetch(PLUGINS))
    modified = []

    loads = base.select { |entry| entry[1] == "UI_Load" }
    fail!("Expected one UI_Load script.") unless loads.length == 1
    loads.first[2] = Zlib::Deflate.deflate(remove_updater(Zlib::Inflate.inflate(loads.first[2]), "UI_Load"))
    modified << { "bundle" => BASE, "script" => "UI_Load", "removedLines" => 5 }

    multi = unique(plugins, "Multi Save")
    fail!("Expected one Multi Save script.") unless multi[2].length == 1 && multi[2][0][0] == "Multi Save.rb"
    multi[2][0][1] = Zlib::Deflate.deflate(remove_updater(Zlib::Inflate.inflate(multi[2][0][1]), "Multi Save"))
    modified << { "bundle" => PLUGINS, "plugin" => "Multi Save", "removedLines" => 5 }

    title = unique(plugins, "Pantalla de Título Animada")
    intros = title[2].select { |script| script[0] == "[000] Scripts/Scene Intro.rb" }
    fail!("Expected one animated title intro script.") unless intros.length == 1
    intros.first[1] = Zlib::Deflate.deflate(remove_lines(Zlib::Inflate.inflate(intros.first[1]), [
      /^\s*\$DiscordRPC&\.start_rich_presence\s+if\s+\$DiscordRPC\s+&&\s+!\$joiplay\s*$/
    ], "Animated title Discord callback"))
    modified << { "bundle" => PLUGINS, "plugin" => title[0], "script" => intros.first[0], "removedLines" => 1 }

    excluded = lock.fetch("excludedPlugins")
    excluded.each { |name| unique(plugins, name) }
    plugins.reject! { |entry| excluded.include?(entry[0]) }
    expected_names = original_plugins.map(&:first).reject { |name| excluded.include?(name) }
    fail!("Plugin order changed.") unless plugins.map(&:first) == expected_names
    fail!("Base entry order changed.") unless base.map { |entry| entry[0, 2] } == original_base.map { |entry| entry[0, 2] }
    base.each_with_index do |entry, index|
      fail!("Unrelated base script changed.") unless entry[1] == "UI_Load" || entry == original_base[index]
    end
    plugins.each do |entry|
      next if ["Multi Save", "Pantalla de Título Animada"].include?(entry[0])
      fail!("Unrelated plugin changed: #{entry[0]}.") unless entry == unique(original_plugins, entry[0])
    end
    aai = unique(plugins, "Advanced AI System")
    fail!("AAI content changed.") unless aai == unique(original_plugins, aai[0])
    assert_no_integrations(base, plugins)
    output = { BASE => Marshal.dump(base), PLUGINS => Marshal.dump(plugins) }
    summary = {
      "baseEntries" => base.length,
      "pluginEntries" => plugins.length,
      "pluginScripts" => plugins.sum { |entry| entry[2].length },
      "excludedPlugins" => excluded,
      "modifiedScripts" => modified,
      "pluginOrderSha256" => Digest::SHA256.hexdigest(Marshal.dump(expected_names)),
      "aaiUnchanged" => true,
      "aaiEntrySha256" => Digest::SHA256.hexdigest(Marshal.dump(aai))
    }
    [output, summary]
  end

  def self.write_outputs(destination, output, report, source_hashes)
    data_directory = File.join(destination, "Data")
    fail!("Staging Data path is a symlink.") if File.symlink?(data_directory)
    if File.exist?(data_directory)
      fail!("Staging Data path is not a directory.") unless File.directory?(data_directory)
      fail!("Staging Data directory escapes destination.") unless inside?(File.realpath(data_directory), destination)
    end
    all_files = output.merge(REPORT => JSON.pretty_generate(report) + "\n")
    # Validate every replacement first. Atomic rename also preserves the source
    # if a caller accidentally supplied hardlinked copies in its staging folder.
    all_files.each do |relative, bytes|
      target = File.join(destination, relative)
      fail!("Output path is a symlink: #{relative}.") if File.symlink?(target)
      next unless File.exist?(target)
      fail!("Output path is not a regular file: #{relative}.") unless File.file?(target)
      existing = Digest::SHA256.file(target).hexdigest
      allowed = [Digest::SHA256.hexdigest(bytes), source_hashes[relative]].compact
      fail!("Existing staging output differs; preserving #{relative}.") unless allowed.include?(existing)
    end
    Dir.mkdir(data_directory) unless File.directory?(data_directory)
    all_files.each do |relative, bytes|
      target = File.join(destination, relative)
      temporary = target + ".indigo-tmp-#{Process.pid}"
      File.open(temporary, File::WRONLY | File::CREAT | File::EXCL, 0o600) { |file| file.write(bytes) }
      File.rename(temporary, target)
    end
  end

  def self.run(arguments)
    options = {}
    parser = OptionParser.new do |opts|
      opts.banner = "Usage: prepare_bundles.rb --source ORIGINAL --destination STAGING"
      opts.on("--source DIRECTORY") { |value| options[:source] = value }
      opts.on("--destination DIRECTORY") { |value| options[:destination] = value }
    end
    parser.parse!(arguments)
    fail!(parser.banner) unless options[:source] && options[:destination] && arguments.empty?
    source = File.realpath(options[:source])
    destination = File.realpath(options[:destination])
    fail!("Source and staging must be separate existing directories.") unless File.directory?(source) && File.directory?(destination)
    fail!("Source and staging directories overlap.") if inside?(source, destination) || inside?(destination, source)
    lock_path = File.join(__dir__, "bundle-lock.json")
    lock = JSON.parse(File.read(lock_path))
    fail!("Unsupported bundle lock.") unless lock["schemaVersion"] == 1
    input = {}
    source_hashes = {}
    lock.fetch("bundles").each do |relative, entry|
      fail!("Unexpected bundle path in lock.") unless [BASE, PLUGINS].include?(relative)
      bytes = File.binread(File.join(source, relative))
      actual = Digest::SHA256.hexdigest(bytes)
      fail!("Input bundle does not match the fixed local copy: #{relative}.") unless actual == entry.fetch("sha256")
      input[relative] = bytes
      source_hashes[relative] = actual
    end
    fail!("Incomplete bundle lock.") unless input.keys.sort == [BASE, PLUGINS].sort
    output, summary = transform(input, lock)
    report = {
      "schema" => "indigo.anil-bundles.v1", "status" => "transformed-not-device-validated",
      "profile" => lock["profile"], "hostRuby" => RUBY_VERSION,
      "transformerSha256" => Digest::SHA256.file(__FILE__).hexdigest,
      "lockSha256" => Digest::SHA256.file(lock_path).hexdigest,
      "inputBundleSha256" => source_hashes,
      "outputBundleSha256" => output.transform_values { |bytes| Digest::SHA256.hexdigest(bytes) },
      "summary" => summary
    }
    write_outputs(destination, output, report, source_hashes)
    source_hashes.each do |relative, expected|
      fail!("Source changed during preparation.") unless Digest::SHA256.file(File.join(source, relative)).hexdigest == expected
    end
    puts JSON.generate({ "status" => report["status"], "report" => REPORT, "summary" => summary })
  end
end

if $PROGRAM_NAME == __FILE__
  begin
    IndigoAnilBundles.run(ARGV)
  rescue StandardError, SyntaxError => error
    warn "Indigo bundle preparation failed: #{error.class}: #{error.message}"
    exit 1
  end
end
