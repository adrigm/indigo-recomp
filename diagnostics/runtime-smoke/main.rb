# SPDX-License-Identifier: GPL-3.0-only
# Original, asset-free RGSS1 diagnostic. No game code or external Ruby libraries.
# Evidence reports API calls separately from human-observed image/sound/input.
module IndigoRuntimeSmoke
  RESULT_NAME = "runtime-smoke-result.json"
  INPUT_NAMES = [:DOWN, :LEFT, :RIGHT, :UP, :A, :B, :C, :X, :Y, :Z, :L, :R]

  def self.json(value)
    case value
    when Hash
      "{" + value.map { |key, entry| json(key.to_s) + ":" + json(entry) }.join(",") + "}"
    when Array
      "[" + value.map { |entry| json(entry) }.join(",") + "]"
    when String
      '"' + value.gsub(/["\\\x00-\x1f]/) { |char|
        case char
        when '"' then '\\"'
        when "\\" then "\\\\"
        else "\\u%04x" % char.ord
        end
      } + '"'
    when Numeric then value.to_s
    when true then "true"
    when false then "false"
    when nil then "null"
    else json(value.to_s)
    end
  end

  def self.emit(event, details = {})
    line = "INDIGO_RUNTIME_SMOKE " + json({ "event" => event, "run_id" => @report["run_id"] }.merge(details))
    begin
      STDOUT.puts(line)
      STDOUT.flush
    rescue StandardError
    end
    begin
      System.puts(line) if defined?(System) && System.respond_to?(:puts)
    rescue StandardError
    end
  end

  def self.read_options
    options = {
      "duration_seconds" => "20", "run_id" => "manual",
      "require_input" => "false", "play_audio" => "true"
    }
    if File.file?("smoke.conf")
      File.foreach("smoke.conf") do |line|
        next if line.strip.empty? || line.lstrip.start_with?("#")
        key, value = line.strip.split("=", 2)
        options[key] = value if options.key?(key) && value
      end
    end
    options["duration_seconds"] = [[options["duration_seconds"].to_i, 3].max, 120].min
    options["run_id"] = options["run_id"].gsub(/[^a-zA-Z0-9._-]/, "_")[0, 64]
    options
  end

  def self.now
    if Process.respond_to?(:clock_gettime) && defined?(Process::CLOCK_MONOTONIC)
      Process.clock_gettime(Process::CLOCK_MONOTONIC)
    else
      Time.now.to_f
    end
  end

  def self.check(name)
    result = yield
    @report["checks"][name] = { "status" => "passed", "detail" => result }
    emit("check", { "name" => name, "status" => "passed" })
    result
  rescue StandardError => error
    @report["checks"][name] = { "status" => "failed", "error" => error.class.to_s, "message" => error.message.to_s[0, 240] }
    emit("check", { "name" => name, "status" => "failed", "error" => error.class.to_s })
    nil
  end

  def self.write_result(path)
    temporary = path + ".tmp"
    File.open(temporary, "wb") { |file| file.write(json(@report) + "\n") }
    File.rename(temporary, path)
  end

  def self.persist
    wrote = false
    @result_paths.each do |path|
      begin
        write_result(path)
        wrote = true
      rescue StandardError => error
        emit("evidence_write_failed", { "error" => error.class.to_s })
      end
    end
    wrote
  end

  def self.create_tone
    # 800 ms of original 440 Hz PCM, with a 30 ms envelope to avoid clicks.
    rate = 22050
    samples = (rate * 0.8).to_i
    pcm = (0...samples).map do |index|
      edge = [index / 661.5, (samples - index - 1) / 661.5, 1.0].min
      (Math.sin(index * 2.0 * Math::PI * 440.0 / rate) * 12000 * edge).to_i
    end.pack("s<*")
    header = ["RIFF", 36 + pcm.bytesize, "WAVE", "fmt ", 16, 1, 1,
              rate, rate * 2, 2, 16, "data", pcm.bytesize].pack("a4Va4a4VvvVVvva4V")
    @tone_path = "runtime-smoke-tone.wav"
    File.open(@tone_path, "wb") { |file| file.write(header); file.write(pcm) }
    @report["audio"]["generated_pcm_bytes"] = pcm.bytesize
  end

  def self.play_tone(reason, elapsed)
    @report["audio"]["attempt_count"] += 1
    @audio_last_attempt_time = now
    Audio.se_play(@tone_path, 80, 100)
    @report["audio"]["play_count"] += 1
    @report["audio"]["last_play_elapsed_ms"] = (elapsed * 1000).to_i
    @report["audio"]["last_reason"] = reason
    emit("audio_play", { "play_count" => @report["audio"]["play_count"], "reason" => reason })
    { "generated_pcm_bytes" => @report["audio"]["generated_pcm_bytes"], "playback_call" => "accepted", "audibility" => "not_observed" }
  rescue StandardError => error
    @report["audio"]["error_count"] += 1
    @report["audio"]["last_error"] = { "error" => error.class.to_s, "message" => error.message.to_s[0, 240] }
    @report["checks"]["audio_playback_api"] = { "status" => "failed", "error" => error.class.to_s }
    emit("audio_error", { "error" => error.class.to_s, "reason" => reason })
    raise
  end

  def self.draw(elapsed, duration, held)
    bitmap = @sprite.bitmap
    bitmap.fill_rect(0, 0, 512, 384, Color.new(14, 23, 38))
    bitmap.fill_rect(16, 16, 480, 48, Color.new(30, 65, 92))
    bitmap.font.size = 23
    bitmap.font.color = Color.new(235, 245, 255)
    bitmap.draw_text(28, 22, 452, 34, "INDIGO / RUNTIME SMOKE")
    bitmap.font.size = 17
    lines = [
      "Original RGSS1 fixture - 512 x 384",
      "Ruby " + RUBY_VERSION + " / native Graphics + Input + Audio",
      "Move D-pad. Confirm (RGSS C) replays the beep.",
      "Held: " + (held.empty? ? "none" : held.join(" ")),
      "Input: %d / audio plays: %d / errors: %d" % [@report["input_events"].length, @report["audio"]["play_count"], @report["audio"]["error_count"]],
      "Auto-exit in %.1f seconds" % [duration - elapsed, 0].max,
      @report["audio"]["enabled"] ? "Audio ON: 0.8s beep every 5s. Listen to confirm." : "Audio OFF (play_audio=false)."
    ]
    lines.each_with_index { |line, index| bitmap.draw_text(24, 82 + index * 29, 472, 27, line) }
    bitmap.fill_rect(24, 302, 464, 4, Color.new(50, 67, 87))
    width = (464 * [elapsed / duration, 1.0].min).to_i
    bitmap.fill_rect(24, 302, width, 4, Color.new(67, 210, 178))
    bitmap.fill_rect(@marker_x, @marker_y, 20, 20, Color.new(250, 189, 71))
    bitmap.font.size = 15
    bitmap.draw_text(24, 344, 464, 24, "run: " + @report["run_id"])
  end

  def self.run
    options = read_options
    @report = {
      "schema" => "indigo.runtime-smoke.v1", "run_id" => options["run_id"],
      "started_utc" => Time.now.utc.strftime("%Y-%m-%dT%H:%M:%SZ"),
      "status" => "running", "duration_seconds" => options["duration_seconds"],
      "checks" => {}, "input_events" => [], "frames" => 0,
      "audio" => { "enabled" => options["play_audio"] == "true", "tone_hz" => 440, "duration_ms" => 800,
                   "repeat_interval_ms" => 5000, "attempt_count" => 0, "play_count" => 0, "error_count" => 0,
                   "last_error" => nil, "audibility" => "not_observed" },
      "manual_observations" => { "rendered_image" => "not_observed", "audio_audibility" => "not_observed" }
    }
    @result_paths = [RESULT_NAME]
    emit("started")
    check("ruby") do
      roundtrip = Marshal.load(Marshal.dump([1, "smoke", true])) == [1, "smoke", true]
      raise "Marshal roundtrip failed" unless roundtrip
      { "version" => RUBY_VERSION, "platform" => RUBY_PLATFORM, "marshal_roundtrip" => roundtrip }
    end
    check("system_data_directory") do
      directory = System.data_directory
      raise "System.data_directory is not a directory" unless File.directory?(directory)
      path = File.join(directory, RESULT_NAME)
      @result_paths.unshift(path) unless File.expand_path(path) == File.expand_path(RESULT_NAME)
      write_result(path)
      raise "Evidence readback failed" unless File.read(path).include?(options["run_id"])
      { "write_readback" => true, "storage" => "system_data_directory" }
    end
    persist
    check("graphics_setup") do
      Graphics.resize_screen(512, 384)
      Graphics.frame_rate = 60
      @sprite = Sprite.new
      @sprite.bitmap = Bitmap.new(512, 384)
      @marker_x = 246
      @marker_y = 318
      raise "Unexpected logical dimensions" unless Graphics.width == 512 && Graphics.height == 384
      { "width" => Graphics.width, "height" => Graphics.height, "frame_rate" => Graphics.frame_rate }
    end
    check("input_setup") do
      @keys = INPUT_NAMES.select { |name| Input.const_defined?(name) }.map { |name| [name.to_s, Input.const_get(name)] }
      raise "Missing directional input constants" unless [:DOWN, :LEFT, :RIGHT, :UP].all? { |name| Input.const_defined?(name) }
      Input.update
      @keys.each { |_, key| Input.press?(key); Input.trigger?(key) }
      { "polled_keys" => @keys.map { |name, _| name } }
    end
    if options["play_audio"] == "true"
      check("audio_playback_api") { create_tone; play_tone("startup", 0) }
    else
      @report["checks"]["audio_playback_api"] = { "status" => "skipped", "reason" => "play_audio=false" }
    end
    raise "Graphics or Input setup failed" unless @sprite && @sprite.bitmap && @keys

    started = now
    frames = 0
    last_heartbeat = -1
    next_audio_elapsed = 5.0
    duration = options["duration_seconds"]
    while (elapsed = now - started) < duration && frames < duration * 240
      Input.update
      held = []
      audio_requested = false
      @keys.each do |name, key|
        held << name if Input.press?(key)
        next unless Input.trigger?(key)
        event = { "key" => name, "frame" => frames, "elapsed_ms" => (elapsed * 1000).to_i }
        @report["input_events"] << event if @report["input_events"].length < 256
        emit("input", event)
        audio_requested = true if name == "C"
      end
      if options["play_audio"] == "true" && @tone_path && (elapsed >= next_audio_elapsed || audio_requested)
        # A one-second cooldown prevents rapid confirm taps overlapping sounds.
        if !@audio_last_attempt_time || now - @audio_last_attempt_time >= 1.0
          begin
            play_tone(audio_requested ? "confirm_input" : "interval", elapsed)
          rescue StandardError
            # Keep rendering/input usable; play_tone records the API failure.
          end
          next_audio_elapsed = elapsed + 5.0
          persist
        end
      end
      @marker_x += (Input.press?(Input::RIGHT) ? 3 : 0) - (Input.press?(Input::LEFT) ? 3 : 0)
      @marker_y += (Input.press?(Input::DOWN) ? 3 : 0) - (Input.press?(Input::UP) ? 3 : 0)
      @marker_x = [[@marker_x, 24].max, 468].min
      @marker_y = [[@marker_y, 310].max, 325].min
      draw(elapsed, duration, held)
      Graphics.update
      frames += 1
      @report["frames"] = frames
      @report["elapsed_ms"] = (elapsed * 1000).to_i
      if elapsed.to_i != last_heartbeat
        last_heartbeat = elapsed.to_i
        persist
      end
    end
    @report["checks"]["graphics_update"] = { "status" => frames > 0 ? "passed" : "failed", "frames" => frames }
    @report["checks"]["input_polling"] = { "status" => frames > 0 ? "passed" : "failed", "observed_events" => @report["input_events"].length }
    if options["require_input"] == "true"
      @report["checks"]["input_event_required"] = { "status" => @report["input_events"].empty? ? "failed" : "passed" }
    end
    @report["exit_reason"] = elapsed >= duration ? "duration_reached" : "frame_limit_reached"
    if @report["exit_reason"] == "frame_limit_reached"
      @report["checks"]["frame_pacing"] = { "status" => "failed", "reason" => "More than 240 frames per requested second" }
    end
    @report["status"] = @report["checks"].values.any? { |entry| entry["status"] == "failed" } ? "failed" : "passed"
  rescue StandardError => error
    @report ||= { "schema" => "indigo.runtime-smoke.v1", "run_id" => "setup-error", "checks" => {} }
    @result_paths ||= [RESULT_NAME]
    @report["status"] = "failed"
    @report["fatal"] = { "error" => error.class.to_s, "message" => error.message.to_s[0, 240] }
    emit("fatal", { "error" => error.class.to_s })
  ensure
    @report["status"] = "aborted" if @report && @report["status"] == "running"
    begin
      Audio.se_stop
    rescue StandardError
    end
    begin
      if @sprite
        @sprite.bitmap.dispose if @sprite.bitmap && !@sprite.bitmap.disposed?
        @sprite.dispose unless @sprite.disposed?
      end
    rescue StandardError => error
      @report["status"] = "failed"
      @report["cleanup_error"] = error.class.to_s
    end
    @report["finished_utc"] = Time.now.utc.strftime("%Y-%m-%dT%H:%M:%SZ") if @report
    if @report
      stored = persist
      emit("finished", { "status" => @report["status"], "frames" => @report["frames"], "evidence_written" => stored })
    end
  end
end

IndigoRuntimeSmoke.run
