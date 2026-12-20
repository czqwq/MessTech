/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.sound;

import java.nio.ShortBuffer;
import java.util.ArrayDeque;

import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.SoundCategory;

import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL10;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.sound.MuLaw;
import li.cil.oc2.sound.SoundCards;

/** OC2's spatial, prebuffered, mono sound stream adapted to the Minecraft 1.7.10 OpenAL listener. */
@SideOnly(Side.CLIENT)
final class PlaybackStream {

    private static final int PREBUFFER_MS = 150;
    private static final int QUEUE_MS = 750;
    private static final int MAX_BUFFERS = 32;
    private static final long TIMEOUT_NS = 2_000_000_000L;
    private static final ShortBuffer PCM = BufferUtils.createShortBuffer(22050 / 4);

    private final int source;
    final int rate;
    private final ArrayDeque<Chunk> queued = new ArrayDeque<>();
    private int queuedSamples;
    private long receivedAt;
    private float x;
    private float y;
    private float z;

    static PlaybackStream create(int rate) {
        int source = AL10.alGenSources();
        if (source == 0 || !AL10.alIsSource(source)) {
            AL10.alGetError();
            return null;
        }
        return new PlaybackStream(source, rate);
    }

    private PlaybackStream(int source, int rate) {
        this.source = source;
        this.rate = rate;
        // Paulscode controls the listener's master gain. Apply the record slider and linear falloff ourselves
        // instead of changing Minecraft's global distance model.
        AL10.alSourcef(source, AL10.AL_ROLLOFF_FACTOR, 0);
    }

    void enqueue(float x, float y, float z, byte[] data) {
        reclaim();
        if (AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE) == AL10.AL_STOPPED) {
            // A stopped source advertises even newly submitted buffers as processed until rewound.
            AL10.alSourceRewind(source);
        }
        if (queued.size() >= MAX_BUFFERS || queuedSamples + data.length > rate * QUEUE_MS / 1000) return;
        int id = AL10.alGenBuffers();
        if (id == 0 || !AL10.alIsBuffer(id)) {
            AL10.alGetError();
            return;
        }
        PCM.clear();
        for (byte sample : data) PCM.put(MuLaw.decode(sample));
        PCM.flip();
        AL10.alBufferData(id, AL10.AL_FORMAT_MONO16, PCM, rate);
        AL10.alSourceQueueBuffers(source, id);
        if (AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED) <= queued.size()) {
            AL10.alDeleteBuffers(id);
            AL10.alGetError();
            return;
        }
        queued.addLast(new Chunk(id, data.length));
        queuedSamples += data.length;
        this.x = x;
        this.y = y;
        this.z = z;
        receivedAt = System.nanoTime();
        AL10.alSource3f(source, AL10.AL_POSITION, x, y, z);
    }

    boolean tick(Minecraft client, long now) {
        if (now - receivedAt > TIMEOUT_NS || !AL10.alIsSource(source)) return false;
        reclaim();
        double distance = Math.sqrt(client.thePlayer.getDistanceSq(x, y, z));
        float volume = client.gameSettings.getSoundLevel(SoundCategory.RECORDS);
        if (distance > SoundCards.AUDIBLE_DISTANCE || volume <= 0
            || client.gameSettings.getSoundLevel(SoundCategory.MASTER) <= 0) return false;
        AL10.alSourcef(source, AL10.AL_GAIN, volume * (1 - (float) distance / SoundCards.AUDIBLE_DISTANCE));

        int state = AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE);
        if (client.isGamePaused()) {
            receivedAt = now;
            if (state == AL10.AL_PLAYING) AL10.alSourcePause(source);
        } else if (state == AL10.AL_PAUSED || (state != AL10.AL_PLAYING && queuedSamples > 0
            && (queuedSamples >= rate * PREBUFFER_MS / 1000 || now - receivedAt > PREBUFFER_MS * 1_000_000L))) {
                AL10.alSourcePlay(source);
            }
        return true;
    }

    private void reclaim() {
        int processed = AL10.alGetSourcei(source, AL10.AL_BUFFERS_PROCESSED);
        while (processed-- > 0 && !queued.isEmpty()) {
            int id = AL10.alSourceUnqueueBuffers(source);
            if (id == 0) break;
            AL10.alDeleteBuffers(id);
            queuedSamples -= queued.removeFirst().samples;
        }
    }

    void release() {
        if (AL10.alIsSource(source)) {
            AL10.alSourceStop(source);
            AL10.alSourcei(source, AL10.AL_BUFFER, 0);
            AL10.alDeleteSources(source);
        }
        while (!queued.isEmpty()) AL10.alDeleteBuffers(queued.removeFirst().id);
        queuedSamples = 0;
    }

    private static final class Chunk {

        final int id;
        final int samples;

        Chunk(int id, int samples) {
            this.id = id;
            this.samples = samples;
        }
    }
}
