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

# The selected runtime reports microseconds. Essentials uses fractional
# seconds and aliases this method before wrapping it for turbo mode.
runtime_uptime = System.method(:uptime)
System.define_singleton_method(:uptime) { runtime_uptime.call / 1_000_000.0 }

$LOAD_PATH.unshift(File.expand_path('indigo-ruby', Dir.pwd))
$DEBUG = false
