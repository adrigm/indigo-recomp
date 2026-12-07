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
end

IndigoAndroid.ensure_directory(IndigoAndroid::SAVE_DIRECTORY)
System.singleton_class.prepend(IndigoAndroid::SaveLocation)
$LOAD_PATH.unshift(File.expand_path('indigo-ruby', Dir.pwd))
$DEBUG = false
