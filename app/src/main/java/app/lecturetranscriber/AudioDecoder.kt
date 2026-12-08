package app.lecturetranscriber

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder

/** MediaExtractor + MediaCodec で音声ファイルを 16kHz モノラル float にデコードする。 */
object AudioDecoder {
    fun decodeTo16kMono(context: Context, uri: Uri): FloatArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) error("音声トラックが見つかりません")
            extractor.selectTrack(trackIndex)

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            // 出力は 16bit PCM が既定。変更通知で float だった場合に備えて保持する
            var floatEncoding = false

            var acc = FloatArray(rate * 60)
            var accLen = 0
            fun ensure(extra: Int) {
                if (accLen + extra > acc.size) acc = acc.copyOf(maxOf(acc.size * 2, accLen + extra))
            }

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx >= 0 -> {
                        if (info.size > 0) {
                            val out = codec.getOutputBuffer(outIdx)!!
                            out.position(info.offset)
                            out.limit(info.offset + info.size)
                            out.order(ByteOrder.nativeOrder())
                            if (floatEncoding) {
                                val fb = out.asFloatBuffer()
                                val n = fb.remaining()
                                val tmp = FloatArray(n)
                                fb.get(tmp)
                                val mono = AudioUtils.downmixToMono(tmp, channels)
                                ensure(mono.size)
                                System.arraycopy(mono, 0, acc, accLen, mono.size)
                                accLen += mono.size
                            } else {
                                val sb = out.asShortBuffer()
                                val n = sb.remaining()
                                val tmp = ShortArray(n)
                                sb.get(tmp)
                                val mono = AudioUtils.downmixToMono(AudioUtils.pcm16ToFloat(tmp), channels)
                                ensure(mono.size)
                                System.arraycopy(mono, 0, acc, accLen, mono.size)
                                accLen += mono.size
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatEncoding = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            of.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                    }
                }
            }
            if (accLen == 0) error("音声をデコードできませんでした")
            return AudioUtils.resampleLinear(acc.copyOf(accLen), rate, AudioUtils.SAMPLE_RATE)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            codec?.release()
            extractor.release()
        }
    }
}
