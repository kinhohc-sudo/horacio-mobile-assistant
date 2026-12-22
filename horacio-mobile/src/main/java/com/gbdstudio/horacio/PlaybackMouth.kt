package com.gbdstudio.horacio

import java.util.ArrayDeque
import kotlin.math.exp
import kotlin.math.sqrt

/** PCM envelopes indexed by accepted AudioTrack frames, never by SPEAKING flags. */
class PlaybackMouth {
    private data class Block(val start: Long, val end: Long, val rms: Double)
    private val blocks = ArrayDeque<Block>()
    private var envelope = 0.0
    private var level = 0
    private var lastTime = 0L
    private var changed = 0L

    @Synchronized fun reset() { blocks.clear(); envelope=0.0; level=0; lastTime=0; changed=0 }

    @Synchronized fun written(data: ByteArray, offset: Int, count: Int, start: Long, rate: Int) {
        val frames=count/2
        var frame=0
        while (frame<frames) {
            val size=minOf((rate/50).coerceAtLeast(1),frames-frame)
            var sum=0.0
            for (i in frame until frame+size) {
                val at=offset+i*2
                val sample=((data[at].toInt() and 255) or (data[at+1].toInt() shl 8)).toShort().toDouble()/32768.0
                sum+=sample*sample
            }
            blocks.addLast(Block(start+frame,start+frame+size,sqrt(sum/size)))
            while (blocks.size>512) blocks.removeFirst()
            frame+=size
        }
    }

    @Synchronized fun sample(played: Long, now: Long): Int {
        while (blocks.isNotEmpty() && blocks.first.end<=played) blocks.removeFirst()
        val current=blocks.peekFirst()
        val rms=if (current!=null && played>=current.start && played<current.end) current.rms else 0.0
        val dt=if(lastTime==0L) .02 else ((now-lastTime)/1e9).coerceIn(0.0,.15)
        lastTime=now
        if(rms<.002) { envelope=0.0; level=0; return 0 }
        val tau=if(rms>envelope) .025 else .055
        envelope+=(rms-envelope)*(1-exp(-dt/tau))
        val next=when(level) {
            0 -> if(envelope>=.15) 2 else if(envelope>=.025) 1 else 0
            1 -> if(envelope>=.15) 2 else if(envelope<.015) 0 else 1
            else -> if(envelope<.015) 0 else if(envelope<.105) 1 else 2
        }
        if(next!=level && (level==0 || next==0 || now-changed>=45_000_000)) { level=next;changed=now }
        return level
    }
}
