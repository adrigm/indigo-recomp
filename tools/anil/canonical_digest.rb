#!/usr/bin/env ruby
# SPDX-License-Identifier: GPL-3.0-only
# Prints the canonical SHA-256 of RGSS script bundles: every script inflated
# and the structure written again with Marshal. Never evaluates the scripts.
# The Android preparation (AnilBundles.canonicalSha256) computes the same value.
require "digest"
require "json"
require "zlib"

module IndigoCanonicalDigest
  def self.digest(bytes, plugins)
    entries = Marshal.load(bytes)
    raise ArgumentError, "A script bundle must be an Array." unless entries.is_a?(Array)
    entries.each do |entry|
      if plugins
        entry[2].each { |script| script[1] = Zlib::Inflate.inflate(script[1]) }
      else
        entry[2] = Zlib::Inflate.inflate(entry[2])
      end
    end
    Digest::SHA256.hexdigest(Marshal.dump(entries))
  end
end

if $PROGRAM_NAME == __FILE__
  directory = ARGV.fetch(0) { abort "Usage: canonical_digest.rb PREPARED_GAME_DIRECTORY" }
  result = {
    "Data/Scripts.rxdata" => IndigoCanonicalDigest.digest(File.binread(File.join(directory, "Data/Scripts.rxdata")), false),
    "Data/PluginScripts.rxdata" => IndigoCanonicalDigest.digest(File.binread(File.join(directory, "Data/PluginScripts.rxdata")), true)
  }
  puts JSON.pretty_generate(result)
end
