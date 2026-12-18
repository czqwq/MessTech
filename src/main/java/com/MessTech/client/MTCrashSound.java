package com.MessTech.client;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

import net.minecraft.crash.CrashReport;

import com.MessTech.init.Config;
import com.MessTech.init.MessTech;

/** Play CrashPipe's WAV independently of Minecraft's sound engine, which may already be shutting down. */
public final class MTCrashSound {

    private static final String SOUND = "/assets/messtech/sounds/crash.wav";
    private static WeakReference<CrashReport> lastReport = new WeakReference<>(null);
    private static Thread playback;

    private MTCrashSound() {}

    public static void play(CrashReport report, boolean exiting) {
        try {
            if (!Config.general.ENABLE_CRASH_SOUND || report == null) return;
            Thread sound = startPlayback(report);
            // The WAV lasts about 2.93 seconds. Never let a stalled audio device prevent the crash report or exit.
            if (exiting) sound.join(4000L);
        } catch (InterruptedException interrupted) {
            Thread.currentThread()
                .interrupt();
        } catch (Throwable failure) {
            // Even a failure to create a thread during an out-of-memory crash must leave crash handling intact.
            MessTech.LOG.warn("Could not start crash sound", failure);
        }
    }

    private static synchronized Thread startPlayback(CrashReport report) {
        // If BetterCrashes fails to show its screen, it falls back to displayCrashReport with the same report.
        // Keep only a weak reference so returning to the menu can release the crashed world.
        if (lastReport.get() == report) return playback;
        Thread sound = new Thread(MTCrashSound::playWav, "MessTech Crash Sound");
        sound.setDaemon(true);
        sound.start();
        lastReport = new WeakReference<>(report);
        playback = sound;
        return sound;
    }

    private static void playWav() {
        try (InputStream resource = MTCrashSound.class.getResourceAsStream(SOUND)) {
            if (resource == null) {
                MessTech.LOG.warn("Missing crash sound {}", SOUND);
                return;
            }
            try (AudioInputStream audio = AudioSystem.getAudioInputStream(new BufferedInputStream(resource));
                SourceDataLine line = AudioSystem.getSourceDataLine(audio.getFormat())) {
                line.open(audio.getFormat());
                line.start();
                byte[] buffer = new byte[8192];
                int count;
                while ((count = audio.read(buffer)) != -1) {
                    line.write(buffer, 0, count);
                }
                line.drain();
            }
        } catch (Exception | LinkageError failure) {
            MessTech.LOG.warn("Could not play crash sound", failure);
        }
    }
}
