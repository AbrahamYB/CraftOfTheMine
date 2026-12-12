package com.botwclimb.dev;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.shrine.totk.TotkRide;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;

import java.io.File;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;

/**
 * Dev only (-Precord): the recorded video at 60 fps, three frames per tick drawn at exactly 0, 1/3 and 2/3 of it, however long drawing took.
 * The frames go straight from the GPU into ffmpeg's NVENC encoder (run-auto/rec.mp4): nothing is encoded on the CPU and no pictures are written.
 */
final class VideoPipe {
    private static final int PER_TICK = 3;
    private static Field residual;
    private static float real;
    private static int next = PER_TICK; // the next of this tick's frames; PER_TICK when none is due
    private static boolean now;
    private static int written, repeated;
    private static ByteBuffer pixels;
    private static byte[] row;
    private static Process ffmpeg;
    private static OutputStream out;

    private VideoPipe() {}

    /** This tick is recorded. Frames the last one did not get to (a slow frame) are filled with its last picture, so that the timing holds. */
    static void tick() {
        while (next < PER_TICK && out != null) {
            write();
            repeated++;
            BotwClimb.LOGGER.info("VideoPipe: frame {} repeats the one before it (drawing was late)", written - 1);
            next++;
        }
        next = 0;
    }

    static int frames() {
        return written;
    }

    /** Before a frame is drawn: if the next recorded moment has come, draw exactly that moment. */
    static void before(DeltaTracker timer) {
        try {
            if (residual == null) {
                residual = DeltaTracker.Timer.class.getDeclaredField("deltaTickResidual");
                residual.setAccessible(true);
            }
            real = residual.getFloat(timer);
            now = next < PER_TICK && real >= next / (float) PER_TICK;
            if (now) residual.setFloat(timer, next / (float) PER_TICK);
            TotkRide.recordPartial = now ? next / (float) PER_TICK : real;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static void after(DeltaTracker timer) {
        if (!now) return;
        now = false;
        next++;
        try {
            residual.setFloat(timer, real);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        //? if <1.21.5 {
        var target = Minecraft.getInstance().getMainRenderTarget();
        if (out == null) start(target.width, target.height);
        pixels.clear();
        org.lwjgl.opengl.GL45C.glGetTextureImage(target.getColorTextureId(), 0, org.lwjgl.opengl.GL11C.GL_RGBA, org.lwjgl.opengl.GL11C.GL_UNSIGNED_BYTE, pixels);
        pixels.get(0, row);
        //?}
        if (out != null) write();
    }

    private static void start(int w, int h) {
        pixels = ByteBuffer.allocateDirect(w * h * 4);
        row = new byte[w * h * 4];
        File dir = Minecraft.getInstance().gameDirectory;
        try {
            ffmpeg = new ProcessBuilder("ffmpeg", "-y", "-loglevel", "warning", "-f", "rawvideo", "-pix_fmt", "rgb0", "-s", w + "x" + h, "-r", "60", "-i", "-",
                    "-vf", "vflip", "-c:v", "h264_nvenc", "-preset", "p5", "-rc", "vbr", "-cq", "21", "-b:v", "0", "-pix_fmt", "yuv420p", "-movflags", "+faststart", "rec.mp4")
                    .directory(dir).redirectErrorStream(true).redirectOutput(new File(dir, "rec-ffmpeg.log")).start();
            out = ffmpeg.getOutputStream();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(VideoPipe::finish));
    }

    private static void write() {
        try {
            out.write(row);
            written++;
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** Ends the video (also when the game is stopped early). */
    static synchronized void finish() {
        if (out == null) return;
        try {
            out.close();
            out = null;
            BotwClimb.LOGGER.info("VideoPipe: {} frames, {} repeated, ffmpeg exit {}", written, repeated, ffmpeg.waitFor());
        } catch (Exception e) {
            BotwClimb.LOGGER.error("VideoPipe: the video did not finish", e);
        }
    }
}
