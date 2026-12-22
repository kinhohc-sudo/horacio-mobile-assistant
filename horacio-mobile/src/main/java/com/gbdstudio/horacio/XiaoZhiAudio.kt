package com.gbdstudio.horacio

import android.annotation.SuppressLint
import android.media.*
import android.os.Build
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** Native Android Opus only. No generic TTS or PCM masquerading as Opus. */
class XiaoZhiAudio(private val failure: () -> Unit) {
    private val mouth = PlaybackMouth()
    fun mouthLevel(): Int {
        val output=track ?: return 0
        if (!playing) return 0
        return runCatching { if(output.playState!=AudioTrack.PLAYSTATE_PLAYING) 0 else mouth.sample(output.playbackHeadPosition.toLong() and 0xffffffffL,System.nanoTime()) }.getOrDefault(0)
    }
    @Volatile private var playbackRate = 24000
    @Volatile private var recording = false
    @Volatile private var recorder: AudioRecord? = null
    private var captureThread: Thread? = null
    @Volatile private var playing = false
    @Volatile private var epoch = 0L
    private var playbackThread: Thread? = null
    private val packets = ArrayBlockingQueue<ByteArray>(2048)
    @Volatile private var stopRequested = false
    @Volatile private var lastPacketNs = 0L
    @Volatile private var track: AudioTrack? = null
    private var submittedFrames = 0L

    fun checkEncoder() {
        check(Build.VERSION.SDK_INT >= 29) { "OPUS_REQUIRES_ANDROID_10" }
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 16000, 1)
            .apply { setInteger(MediaFormat.KEY_BIT_RATE, 32000) }
        check(MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format) != null) { "OPUS_ENCODER_UNAVAILABLE" }
    }

    @SuppressLint("MissingPermission") // Caller requests RECORD_AUDIO before entering this method.
    fun startCapture(allowed: () -> Boolean, send: (ByteArray) -> Unit,
                     selectFrames: ((ByteArray) -> List<ByteArray>)? = null) {
        checkEncoder()
        check(!recording) { "MICROPHONE_BUSY" }
        val minimum = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0) { "MICROPHONE_FORMAT_UNAVAILABLE" }
        val input = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum * 2, 640 * 8))
        check(input.state == AudioRecord.STATE_INITIALIZED) { "MICROPHONE_INIT_FAILED" }
        recorder = input
        recording = true
        captureThread = Thread({
            var encoder: MediaCodec? = null
            try {
                val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
                encoder = codec
                codec.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 16000, 1).apply {
                    setInteger(MediaFormat.KEY_BIT_RATE, 32000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 640 * 4)
                }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                input.startRecording()
                val pcm = ByteArray(640) // 20ms of mono PCM16 at 16kHz.
                val info = MediaCodec.BufferInfo()
                var samples = 0L
                fun drain(timeout: Long) {
                    var index = codec.dequeueOutputBuffer(info, timeout)
                    while (index >= 0) {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            check(info.size <= 4000) { "OPUS_PACKET_TOO_LARGE" }
                            val out = codec.getOutputBuffer(index)!!
                            out.position(info.offset); out.limit(info.offset + info.size)
                            val packet = ByteArray(info.size); out.get(packet)
                            send(packet)
                        }
                        codec.releaseOutputBuffer(index, false)
                        index = codec.dequeueOutputBuffer(info, 0)
                    }
                }
                while (recording && allowed()) {
                    var filled = 0
                    while (recording && filled < pcm.size) {
                        val read = input.read(pcm, filled, pcm.size - filled)
                        if (read < 0 && !recording) break
                        check(read > 0) { "MICROPHONE_READ_FAILED" }
                        filled += read
                    }
                    if (filled == 0) break
                    val selected = if (selectFrames != null && filled == pcm.size) selectFrames(pcm) else listOf(pcm.copyOf(filled))
                    for (frame in selected) {
                        val index = codec.dequeueInputBuffer(10000)
                        check(index >= 0) { "OPUS_INPUT_STALLED" }
                        codec.getInputBuffer(index)!!.apply { clear(); put(frame) }
                        codec.queueInputBuffer(index, 0, frame.size, samples * 1_000_000L / 16000, 0)
                        samples += frame.size / 2
                        drain(10000)
                    }
                }
                val end = codec.dequeueInputBuffer(10000)
                if (end >= 0) codec.queueInputBuffer(end, 0, 0, samples * 1_000_000L / 16000, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                repeat(4) { drain(10000) }
            } catch (_: Exception) {
                if (recording) failure()
            } finally {
                recording = false
                runCatching { input.stop() }; input.release()
                recorder = null
                runCatching { encoder?.stop() }; encoder?.release()
            }
        }, "horacio-mic").also { it.start() }
    }

    fun stopCapture() {
        recording = false
        runCatching { recorder?.stop() }
        if (Thread.currentThread() != captureThread) captureThread?.join(1500)
        check(captureThread?.isAlive != true || Thread.currentThread() == captureThread) { "MICROPHONE_STOP_TIMEOUT" }
        captureThread = null
    }

    fun startPlayback(rate: Int, frameMs: Int, finished: () -> Unit) {
        stopPlayback()
        check(rate in listOf(8000, 12000, 16000, 24000, 48000) && frameMs in listOf(20, 40, 60))
        val ownEpoch = epoch
        stopRequested = false
        playing = true
        playbackThread = Thread({
            var decoder: MediaCodec? = null
            try {
                val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
                decoder = codec
                val head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
                    .put("OpusHead".toByteArray(Charsets.US_ASCII)).put(1).put(1).putShort(0)
                    .putInt(rate).putShort(0).put(0).array()
                val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, rate, 1).apply {
                    setByteBuffer("csd-0", ByteBuffer.wrap(head))
                    setByteBuffer("csd-1", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(0).apply { flip() })
                    setByteBuffer("csd-2", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(80_000_000).apply { flip() })
                }
                codec.configure(format, null, null, 0); codec.start()
                val info = MediaCodec.BufferInfo()
                var timestamp = 0L
                fun drain() {
                    var index = codec.dequeueOutputBuffer(info, 10000)
                    while (index != MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            createTrack(codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE))
                        } else if (index >= 0) {
                            if (info.size > 0 && playing && epoch == ownEpoch) {
                                val out = codec.getOutputBuffer(index)!!
                                out.position(info.offset); out.limit(info.offset + info.size)
                                val data = ByteArray(info.size); out.get(data)
                                val output = track ?: throw IllegalStateException("OUTPUT_FORMAT_MISSING")
                                var written = 0
                                while (written < data.size && playing && epoch == ownEpoch) {
                                    val count = output.write(data, written, data.size - written, AudioTrack.WRITE_BLOCKING)
                                    check(count > 0) { "AUDIO_WRITE_FAILED" }
                                    mouth.written(data,written,count,submittedFrames,playbackRate)
                                    written += count
                                    submittedFrames += count / 2
                                }
                            }
                            codec.releaseOutputBuffer(index, false)
                        }
                        index = codec.dequeueOutputBuffer(info, 0)
                    }
                }
                while (playing && epoch == ownEpoch) {
                    val packet = packets.poll(20, TimeUnit.MILLISECONDS)
                    if (packet != null) {
                        val index = codec.dequeueInputBuffer(10000)
                        check(index >= 0) { "OPUS_DECODER_STALLED" }
                        codec.getInputBuffer(index)!!.apply { clear(); put(packet) }
                        codec.queueInputBuffer(index, 0, packet.size, timestamp, 0)
                        timestamp += frameMs * 1000L
                    }
                    drain()
                    if (stopRequested && packets.isEmpty() && System.nanoTime() - lastPacketNs > 150_000_000) {
                        val output = track
                        val played = output?.playbackHeadPosition?.toLong()?.and(0xffffffffL) ?: 0
                        if (output == null || played >= submittedFrames) {
                            if (playing && epoch == ownEpoch) finished()
                            break
                        }
                    }
                }
            } catch (_: Exception) {
                if (playing && epoch == ownEpoch) failure()
            } finally {
                if (epoch == ownEpoch) playing = false
                if (epoch == ownEpoch) mouth.reset()
                runCatching { decoder?.stop() }; decoder?.release()
                runCatching { track?.pause(); track?.flush(); track?.release() }; track = null
            }
        }, "horacio-speaker").also { it.start() }
    }

    private fun createTrack(rate: Int) {
        playbackRate=rate
        runCatching { track?.release() }
        submittedFrames = 0
        mouth.reset()
        val minimum = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0)
        track = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(minimum * 2, rate / 5 * 2)).setTransferMode(AudioTrack.MODE_STREAM).build().also { it.play() }
    }

    fun packet(data: ByteArray) {
        if (!playing) return
        check(data.isNotEmpty() && data.size <= 4000 && packets.offer(data)) { "AUDIO_BUFFER_LIMIT" }
        lastPacketNs = System.nanoTime()
    }
    fun finishPlayback() { stopRequested = true; lastPacketNs = System.nanoTime() }
    fun stopPlayback() {
        playing = false; epoch++; packets.clear()
        mouth.reset()
        runCatching { track?.pause(); track?.flush() }
        if (Thread.currentThread() != playbackThread) playbackThread?.join(1500)
        check(playbackThread?.isAlive != true || Thread.currentThread() == playbackThread) { "AUDIO_STOP_TIMEOUT" }
        playbackThread = null
    }
    fun close() { stopCapture(); stopPlayback() }
}
