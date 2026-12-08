# SPDX-License-Identifier: GPL-3.0-only
# Loaded by mkxp-z before the imported game's scripts.
module IndigoAndroid
  SAVE_DIRECTORY = File.join(System.data_directory, 'saves', 'indigo-anil').freeze

  def self.ensure_directory(path)
    return if File.directory?(path)

    ensure_directory(File.dirname(path))
    Dir.mkdir(path)
  rescue Errno::EEXIST
    raise unless File.directory?(path)
  end

  module SaveLocation
    def data_directory
      IndigoAndroid::SAVE_DIRECTORY
    end
  end

  # Essentials applies its desktop window size from the player's options.
  # On Android, SDL sizes the surface and preserves the game's aspect ratio.
  module ImmersiveGraphics
    def fullscreen=(enabled)
      super(true) if enabled && !fullscreen
    end

    def scale=(_factor); end

    def center; end
  end
end

IndigoAndroid.ensure_directory(IndigoAndroid::SAVE_DIRECTORY)
System.singleton_class.prepend(IndigoAndroid::SaveLocation)
Graphics.singleton_class.prepend(IndigoAndroid::ImmersiveGraphics)

# The selected runtime reports its clocks in whole microseconds. mkxp-z
# 2.4.2, which Añil's Windows build uses and Essentials expects, reports
# fractional seconds: the play time counts System.uptime, and the phone,
# the weather and some minigames count Graphics.delta. Essentials aliases
# System.uptime before wrapping it for turbo mode, so this runs first.
module IndigoAndroid
  def self.in_seconds(clock, name)
    return unless clock.respond_to?(name)

    microseconds = clock.method(name)
    clock.define_singleton_method(name) { microseconds.call / 1_000_000.0 }
  end
end

IndigoAndroid.in_seconds(System, :uptime)
IndigoAndroid.in_seconds(System, :delta)
IndigoAndroid.in_seconds(Graphics, :delta)
IndigoAndroid.in_seconds(Input, :delta)

$LOAD_PATH.unshift(File.expand_path('indigo-ruby', Dir.pwd))
$DEBUG = false
