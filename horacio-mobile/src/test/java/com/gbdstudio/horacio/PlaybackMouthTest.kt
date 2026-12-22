package com.gbdstudio.horacio

import org.junit.Assert.*
import org.junit.Test

class PlaybackMouthTest {
    private fun pcm(frames:Int,value:Int)=ByteArray(frames*2).also { data ->
        for(i in 0 until frames){data[i*2]=value.toByte();data[i*2+1]=(value shr 8).toByte()}
    }
    @Test fun queuedVoiceDoesNotOpenUntilPlaybackHeadReachesIt() {
        val meter=PlaybackMouth();val data=pcm(480,16000)
        meter.written(data,0,data.size,1000,24000)
        assertEquals(0,meter.sample(0,1_000_000_000))
        assertTrue(meter.sample(1000,1_020_000_000)>0)
        assertEquals(0,meter.sample(1480,1_040_000_000))
    }
    @Test fun digitalPauseAndResetCloseEvenWithMoreQueuedAudio() {
        val meter=PlaybackMouth();val loud=pcm(480,20000);val silence=pcm(480,0)
        meter.written(loud,0,loud.size,0,24000)
        meter.written(silence,0,silence.size,480,24000)
        meter.written(loud,0,loud.size,960,24000)
        assertEquals(2,meter.sample(0,1_000_000_000))
        assertEquals(0,meter.sample(480,1_020_000_000))
        meter.reset();assertEquals(0,meter.sample(960,1_040_000_000))
    }
    @Test fun respectsAcceptedOffsetAndThreeLevels() {
        val meter=PlaybackMouth();val data=pcm(480,0)+pcm(480,2600)
        meter.written(data,960,960,0,24000)
        assertEquals(1,meter.sample(0,1_000_000_000))
    }
    @Test fun serverSpeakingFlagIsNotAnInput() {
        assertEquals(0,PlaybackMouth().sample(0,1_000_000_000))
    }
}
