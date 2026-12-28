package tremor.client.dev;

import com.mojang.blaze3d.platform.GlUtil;
import com.mojang.blaze3d.platform.Window;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import net.minecraft.SharedConstants;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.NarratorStatus;
import net.minecraft.client.Options;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.DatapackLoadFailureScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.RecoverWorldDataScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.ModLoader;
import net.neoforged.fml.ModLoadingIssue;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.i18n.FMLTranslations;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ScreenshotEvent;
import net.neoforged.neoforge.client.gui.LoadingErrorScreen;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.internal.versions.neoforge.NeoForgeVersion;
import tremor.Tremor;
import tremor.client.render.RenderStats;

/**
 * The harness state machine: title screen, open or create the world, wait for terrain, run the script one step per
 * client tick, then save, leave the world and stop the client.
 * <p>
 * Every game interaction happens on the client thread. Anything that can open screens or block (loading a world,
 * pressing confirmation buttons, leaving the world) is queued with {@link Minecraft#tell} instead of running inside a
 * tick handler, the same way vanilla button presses are processed. Handlers never throw: failures go to the report.
 * <p>
 * Game rules of a newly created world ({@code doDaylightCycle}, {@code doWeatherCycle}, {@code doMobSpawning} off)
 * are set through {@link LevelSettings}; an existing world keeps whatever rules it has.
 * <p>
 * Movement keys of a {@code hold} step are pressed again before every client tick and released when it ends, on
 * {@code release}, when a step fails and when the run finishes. A hold without {@code sprint} does not sprint:
 * vanilla's double tap of forward is disarmed before every tick, and a sprint found anyway is stopped and reported.
 * When a hold ends, the report gets what the player did on its ticks and a warning for anything that kept it from
 * walking as asked (spectator, flying, off the ground, an unasked sprint), see {@link HoldTally}.
 * <p>
 * Config values changed by {@code config} steps are put back wherever the run ends (finish, the game shutting down,
 * the watchdog halting the JVM, the JVM shutdown hook), see {@link ConfigOverrides}. A {@code waitfor} step is
 * matched against each chat line in {@link #onChat} as it is written to the report.
 * <p>
 * Two more threads can end the run: the watchdog (timeouts, and a fatal mod loading error, after which NeoForge's game
 * bus never starts and none of the event handlers runs) and a JVM shutdown hook (a crash exits the JVM without
 * {@link Minecraft#stop()}). Moving to {@link State#FINISHED} is therefore atomic, see {@link #claimFinish()}.
 * <p>
 * Exit codes when the watchdog has to halt the JVM: {@value #EXIT_TIMEOUT} global timeout,
 * {@value #EXIT_STUCK_AFTER_FINISH} no exit after finishing, {@value #EXIT_MOD_LOADING_FAILED} no exit after a fatal
 * mod loading error, {@value #EXIT_STARTUP_FAILED} no exit after the harness failed to start.
 */
final class AutoTestRunner {
    private enum State { BOOT, LOADING, SETTLING, RUNNING, FINISHED }

    static final int EXIT_TIMEOUT = 3;
    static final int EXIT_STUCK_AFTER_FINISH = 4;
    static final int EXIT_MOD_LOADING_FAILED = 5;
    static final int EXIT_STARTUP_FAILED = 6;

    /** Initial terrain wait before the script starts; after it, {@link #SETTLE_EXTRA_TICKS} more ticks. */
    private static final int SETTLE_TIMEOUT_TICKS = 1200;
    private static final int SETTLE_EXTRA_TICKS = 40;
    /** Terrain counts as ready when chunk and section counts have not changed for this long with an idle mesher. */
    private static final int TERRAIN_STABLE_TICKS = 20;
    private static final int SCREENSHOT_TIMEOUT_TICKS = 100;
    /** A bench that sees no frames (window minimised) is cut off this many ticks after its tick budget. */
    private static final int BENCH_STALL_TICKS = 200;
    /** A screen still open this long after the player has joined is closed. */
    private static final int STUCK_SCREEN_TICKS = 900;
    private static final int MAX_AUTO_CONFIRMS = 8;
    private static final long WATCHDOG_GRACE_MS = 60_000;
    private static final long SHUTDOWN_GRACE_MS = 120_000;
    /** After a fatal mod loading error the stop is only queued on the client task queue; halt if it did not work. */
    private static final long MOD_LOADING_STOP_GRACE_MS = 30_000;
    /** After a failed start: halt if the game is still running this long after the harness was initialised. */
    private static final long STARTUP_FAILURE_HALT_MS = 300_000;
    /** Consecutive watchdog polls (one per second) that must see the fatal mod loading error state. */
    private static final int LOADING_ERROR_POLLS = 2;
    private static final String SCREENSHOT_FAILURE_KEY = "screenshot.failure";
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** Chunks drawn around the player; TREMOR_AUTOTEST_RD sets more (benchmarks of giants seen from far). */
    private static final int RENDER_DISTANCE = System.getenv("TREMOR_AUTOTEST_RD") != null
            ? Integer.parseInt(System.getenv("TREMOR_AUTOTEST_RD")) : 12;
    /** Mojang name of {@code LocalPlayer}'s protected double-tap sprint window, see {@link #suppressDoubleTapSprint}. */
    private static final String SPRINT_TRIGGER_FIELD = "sprintTriggerTime";
    /** Button labels that mean "go ahead" on screens that can interrupt world loading, in order of preference. */
    private static final List<String> CONFIRM_KEYS = List.of(
            "selectWorld.backupJoinSkipButton", "gui.yes", "gui.proceed", "gui.continue");

    private final AutoTest.Config config;
    private final Script script;
    private final Report report;
    private final long deadlineNanos;
    private final Minecraft mc = Minecraft.getInstance();
    private final ConfigOverrides configOverrides = new ConfigOverrides();

    private final Object stateLock = new Object();
    private volatile State state = State.BOOT;
    private volatile long tick;
    private volatile long finishRequestedAtMillis;
    private volatile long stopGraceMs = SHUTDOWN_GRACE_MS;
    private volatile int stopExitCode = EXIT_STUCK_AFTER_FINISH;
    private volatile Thread clientThread;
    private boolean clientPrepared;

    private boolean launchRan;
    private volatile boolean launchFailed;
    private Screen lastConfirmed;
    private Screen lastErrorScreen;
    private int confirms;
    private int inWorldScreenTicks;
    /** A respawn was requested and the death screen closed; reset once the player is alive again. */
    private boolean respawnRequested;

    private int settleTicks;
    private boolean settled;
    private int settleExtra;
    private int stableTicks;
    private int lastChunks = -1;
    private int lastSections = -1;

    /**
     * {@code -Dtremor.autotest.watch=true}: every tick the camera turns or the player moves by more than its own speed
     * between two ticks (the server turned or moved it: no script step does that) is reported, a lag test's eyes.
     */
    private static final boolean WATCH = Boolean.getBoolean("tremor.autotest.watch");
    /** The player at the end of the last tick: yaw, pitch, x, y, z, speed. */
    private double[] watched;

    private int stepIndex;
    private volatile int executed;
    private Script.Step current;
    private int stepTicks;
    private int waitLeft;
    private volatile FrameBench bench;
    private volatile int benchCount;
    private String pendingShot;
    private int shotSerial;
    private volatile int shotSaved;
    /** {@code lookat lair}: the camera is kept turned along the nearest lair's way, inward (1) or out (-1); 0: not. */
    private int steer;
    /** {@code lookat path}: the points ({x, z} each) the camera is kept turned toward in turn (steer 3), the next one. */
    private double[][] path;
    private int pathAt;
    /** Ticks the lair's walker has been walking into something; over 100: making for the way's next point, so long. */
    private int pinned;
    /** {@code pitch}: the camera's pitch held every frame, or NaN. */
    private volatile float heldPitch = Float.NaN;
    /** A turn of the head on its way: from and to (yaw, pitch), from which client tick, over how many; null: none. */
    private float[] turn;
    private int turned;
    /**
     * {@code every film <prefix>}: sixty frames a second of the game's own time and none missed,
     * however long each takes to draw and to save: the game's clock ({@link net.minecraft.Util#timeSource}, which the
     * client, its server and a shader pack all go by) stands still but for a sixtieth of a second after every frame.
     * A run that records its sound keeps its pace instead and films nothing.
     */
    static final int FILM = Integer.MIN_VALUE;
    /** The game's clock while it is filmed (nanoseconds), and the clock it had. */
    private volatile long filmClock;
    private net.minecraft.util.TimeSource.NanoTimeSource realClock;
    private boolean filming;
    /** Frames still being written: the film waits when they are many, or they would fill the memory. */
    private final java.util.concurrent.atomic.AtomicInteger saving = new java.util.concurrent.atomic.AtomicInteger();
    /** The {@code every} step's period in ticks (0: off), and its prefix. */
    private int everyTicks, everyFirst;
    /** Below 0: so many frames in every tick; the last part of a tick filmed, and how many were missed. */
    private long everyAt;
    private int everyMissed;
    private long everySince;
    private String everyPrefix;
    /** The next frame's number by prefix, so a film paused for a burst under another prefix goes on, not over. */
    private final java.util.Map<String, Integer> everyCount = new java.util.HashMap<>();
    /** The running hold step, client thread only. */
    private Hold hold;
    /** The running waitfor step, client thread only. */
    private WaitFor waitFor;
    /** {@code LocalPlayer.sprintTriggerTime}, or {@code null} if it cannot be reached; client thread only. */
    private Field sprintTriggerTime;
    private boolean sprintTriggerResolved;

    /** Whether every sound the client is asked to play is reported ({@code sounds on}). */
    private boolean sounds;

    /** A sound the client is asked to play: reported while {@code sounds on} (heard or not: the runs are muted). */
    private void onSound(net.neoforged.neoforge.client.event.sound.PlaySoundEvent event) {
        net.minecraft.client.resources.sounds.SoundInstance sound = event.getOriginalSound();
        if (!sounds || sound == null || sound.resolve(Minecraft.getInstance().getSoundManager()) == null) {
            return; // (resolved first: its volume and pitch are its sound's, unknown until then)
        }
        net.minecraft.world.phys.Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        report.line(String.format(Locale.ROOT, "SOUND %s at %.1f %.1f %.1f, %.1f blocks off, volume %.2f, pitch %.2f",
                sound.getLocation(), sound.getX(), sound.getY(), sound.getZ(),
                sound.isRelative() ? 0 : cam.distanceTo(new net.minecraft.world.phys.Vec3(sound.getX(), sound.getY(),
                        sound.getZ())), sound.getVolume(), sound.getPitch()));
    }

    private AutoTestRunner(AutoTest.Config config, Script script, Report report) {
        this.config = config;
        this.script = script;
        this.report = report;
        this.deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(config.timeoutSeconds());
        report.tickSource(() -> tick);
    }

    /** Reads the script and writes the report header; throws if the script cannot be read. */
    static AutoTestRunner create(AutoTest.Config config, Report report) throws IOException {
        AutoTestRunner runner = new AutoTestRunner(config, Script.load(config.script()), report);
        runner.writeHeader();
        return runner;
    }

    Path reportDir() {
        return report.dir();
    }

    void register(IEventBus modBus) {
        // Watchdog and shutdown hook first: if anything below fails, mod loading fails and the watchdog reports it.
        startWatchdog();
        Runtime.getRuntime().addShutdownHook(new Thread(this::onJvmShutdown, "Tremor autotest shutdown hook"));
        IEventBus bus = NeoForge.EVENT_BUS;
        modBus.addListener(FMLClientSetupEvent.class, e -> e.enqueueWork(this::prepareClient));
        bus.addListener(ClientTickEvent.Pre.class, this::onClientTickPre);
        bus.addListener(ClientTickEvent.Post.class, this::onClientTick);
        // The integrated server's whole ticks for the bench: the first of a tick's start listeners, the last of its end's.
        bus.addListener(EventPriority.HIGHEST, false, net.neoforged.neoforge.event.tick.ServerTickEvent.Pre.class,
                ServerTicks::onStart);
        bus.addListener(EventPriority.LOWEST, true, net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class,
                ServerTicks::onEnd);
        bus.addListener(RenderFrameEvent.Pre.class, this::onFrameStart);
        bus.addListener(RenderFrameEvent.Post.class, this::onFrameEnd);
        bus.addListener(ScreenEvent.Opening.class, this::onScreenOpening);
        bus.addListener(EventPriority.LOWEST, true, ClientChatReceivedEvent.class, this::onChat);
        bus.addListener(GameShuttingDownEvent.class, this::onGameShuttingDown);
        bus.addListener(net.neoforged.neoforge.client.event.sound.PlaySoundEvent.class, this::onSound);
        bus.addListener(net.neoforged.neoforge.client.event.CalculateDetachedCameraDistanceEvent.class,
                e -> e.setDistance(cameraDistance));
    }

    /** The third-person camera's distance ({@code view}), vanilla's 4 unless a script asked for another. */
    private float cameraDistance = 4;

    // ---- startup failure ---------------------------------------------------------------------------------------

    /**
     * The harness cannot start (unreadable script, invalid path): records the error, completes the report with
     * {@code FINISH}, the summary and {@code END}, and stops the game once loading has finished.
     */
    static void failStartup(Report report, Throwable error) {
        report.raw("Tremor autotest report");
        report.raw("started   " + LocalDateTime.now().format(TIMESTAMP));
        report.raw("script    " + System.getProperty(AutoTest.PROPERTY));
        report.raw("report    " + report.dir());
        report.error("cannot start the harness", error);
        writeSummaryBlock(report, "aborted: startup failed", State.BOOT, 0, 0, 0);
        report.line("stopping the client once loading has finished");
        report.raw("END");
        report.close();
        stopOnceLoaded();
    }

    /**
     * Stops the game as soon as loading has finished (a screen is up and the loading overlay is gone), for a run the
     * harness could not start. A fatal mod loading error keeps NeoForge's game bus from starting, so the tick handler
     * never runs then; a backstop thread queues the stop on the client task queue instead, and halts the JVM with
     * {@value #EXIT_STARTUP_FAILED} if the game is still alive {@link #STARTUP_FAILURE_HALT_MS} after this call.
     */
    static void stopOnceLoaded() {
        Minecraft mc = Minecraft.getInstance();
        AtomicBoolean ticked = new AtomicBoolean();
        AtomicBoolean stopping = new AtomicBoolean();
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> {
            ticked.set(true);
            if (mc.getOverlay() == null && mc.screen != null && stopping.compareAndSet(false, true)) {
                Tremor.LOGGER.error("[autotest] the harness could not start, stopping the game");
                mc.stop();
            }
        });
        Thread backstop = new Thread(() -> {
            long deadline = System.currentTimeMillis() + STARTUP_FAILURE_HALT_MS;
            int loadingErrorPolls = 0;
            try {
                while (System.currentTimeMillis() < deadline) {
                    TimeUnit.SECONDS.sleep(1);
                    loadingErrorPolls = !ticked.get() && fatalLoadingError(mc) ? loadingErrorPolls + 1 : 0;
                    if (loadingErrorPolls >= LOADING_ERROR_POLLS && stopping.compareAndSet(false, true)) {
                        Tremor.LOGGER.error("[autotest] mod loading failed and the harness could not start, stopping the game");
                        mc.execute(mc::stop);
                    }
                }
            } catch (InterruptedException e) {
                return;
            }
            Tremor.LOGGER.error("[autotest] the game is still running {} s after the harness failed to start, halting the JVM",
                    STARTUP_FAILURE_HALT_MS / 1000);
            Runtime.getRuntime().halt(EXIT_STARTUP_FAILED);
        }, "Tremor autotest startup-failure watchdog");
        backstop.setDaemon(true);
        backstop.start();
    }

    // ---- setup -------------------------------------------------------------------------------------------------

    private void writeHeader() {
        report.raw("Tremor autotest report");
        report.raw("started   " + LocalDateTime.now().format(TIMESTAMP));
        report.raw("script    " + script.path() + " (" + script.steps().size() + " steps, "
                + script.errorCount() + " invalid)");
        report.raw("world     '" + config.world() + "', seed " + config.seed() + ", fresh " + config.fresh());
        report.raw("timeout   " + config.timeoutSeconds() + " s");
        report.raw("report    " + report.dir());
        report.raw("shots     " + report.dir().resolve("screenshots"));
        for (Script.Step step : script.steps()) {
            if (step.kind() == Script.Kind.INVALID) {
                report.raw("invalid   line " + step.line() + ": " + step.text() + "  [" + step.source() + "]");
            }
        }
    }

    /** Client thread, once: unattended options and the environment block. */
    private void prepareClient() {
        if (clientPrepared) {
            return;
        }
        clientPrepared = true;
        clientThread = Thread.currentThread();
        try {
            applyOptions();
        } catch (Throwable t) {
            report.error("cannot apply options", t);
        }
        try {
            writeEnvironment();
        } catch (Throwable t) {
            report.error("cannot collect environment info", t);
        }
    }

    private void applyOptions() {
        Options options = mc.options;
        options.pauseOnLostFocus = false;
        options.onboardAccessibility = false;
        options.joinedFirstServer = true;
        options.tutorialStep = TutorialSteps.NONE;
        options.enableVsync().set(false);
        options.framerateLimit().set(Options.UNLIMITED_FRAMERATE_CUTOFF);
        options.renderDistance().set(RENDER_DISTANCE);
        // Silent, unless the sound is to be heard or recorded (TREMOR_AUTOTEST_SOUND, with OpenAL Soft's wave writer).
        options.getSoundSourceOptionInstance(SoundSource.MASTER).set(System.getenv("TREMOR_AUTOTEST_SOUND") != null ? 1.0 : 0.0);
        if (System.getenv("TREMOR_AUTOTEST_SOUND") != null) {
            options.getSoundSourceOptionInstance(SoundSource.MUSIC).set(0.0);
        }
        options.narrator().set(NarratorStatus.OFF);
        // hold presses keys with KeyMapping.setDown, which flips a key in toggle mode instead of pressing it.
        options.toggleCrouch().set(false);
        options.toggleSprint().set(false);
        options.autoJump().set(false);
        options.save();
    }

    private void writeEnvironment() {
        Window window = mc.getWindow();
        Options options = mc.options;
        Runtime runtime = Runtime.getRuntime();
        report.raw("environment");
        report.raw("  minecraft   " + SharedConstants.getCurrentVersion().getName() + ", neoforge "
                + NeoForgeVersion.getVersion() + ", " + ModList.get().size() + " mods loaded");
        report.raw("  java        " + System.getProperty("java.version") + " (" + System.getProperty("java.vm.name")
                + ", " + System.getProperty("java.vendor") + ")");
        report.raw("  os          " + System.getProperty("os.name") + " " + System.getProperty("os.version") + " "
                + System.getProperty("os.arch"));
        report.raw("  cpu         " + GlUtil.getCpuInfo() + ", " + runtime.availableProcessors() + " threads");
        report.raw("  heap        max " + runtime.maxMemory() / (1024 * 1024) + " MB");
        report.raw("  gl          " + GlUtil.getRenderer() + " | " + GlUtil.getVendor() + " | " + GlUtil.getOpenGLVersion());
        report.raw("  window      " + window.getWidth() + "x" + window.getHeight() + (window.isFullscreen() ? " fullscreen" : ""));
        report.raw("  options     render distance " + options.renderDistance().get() + ", simulation distance "
                + options.simulationDistance().get() + ", graphics " + options.graphicsMode().get()
                + ", framerate limit " + options.framerateLimit().get() + " (260 = unlimited), vsync "
                + options.enableVsync().get() + ", pauseOnLostFocus " + options.pauseOnLostFocus);
        report.raw("");
    }

    // ---- events ------------------------------------------------------------------------------------------------

    private void onClientTick(ClientTickEvent.Post event) {
        keepOffTheMouse();
        FrameBench b = bench;
        if (b != null) {
            b.onTickEnd(System.nanoTime());
            b.onServer(System.nanoTime());
        }
        tick++;
        if (state == State.FINISHED) {
            return;
        }
        if (respawnRequested && mc.player != null && mc.player.isAlive()) {
            respawnRequested = false;
        }
        try {
            if (!clientPrepared) {
                prepareClient();
            }
            if (System.nanoTime() > deadlineNanos) {
                report.error("global timeout of " + config.timeoutSeconds() + " s reached in state " + state
                        + (mc.screen != null ? ", screen " + describe(mc.screen) : ""));
                finish("timeout");
                return;
            }
            respawnIfDead();
            if (WATCH) {
                watch();
            }
            switch (state) {
                case BOOT -> tickBoot();
                case LOADING -> tickLoading();
                case SETTLING -> tickSettling();
                case RUNNING -> tickRunning();
                default -> {
                }
            }
            LocalPlayer p = mc.player;
            watched = !WATCH || p == null ? null : new double[]{p.getYRot(), p.getXRot(), p.getX(), p.getY(), p.getZ(),
                    p.getDeltaMovement().length()};
        } catch (Throwable t) {
            report.error("unexpected exception in state " + state, t);
            finish("aborted: exception");
        }
    }

    /** {@link #WATCH}: what turned or moved the player since the end of the last tick, before this tick's steps. */
    private void watch() {
        LocalPlayer p = mc.player;
        double[] w = watched;
        if (p == null || w == null || state != State.RUNNING) {
            return;
        }
        float yaw = net.minecraft.util.Mth.wrapDegrees(p.getYRot() - (float) w[0]), pitch = p.getXRot() - (float) w[1];
        if (Math.abs(yaw) > 0.5f || Math.abs(pitch) > 0.5f) {
            report.line(String.format(Locale.ROOT, "WATCH camera turned by %.1f, %.1f (to %.1f, %.1f)", yaw, pitch,
                    p.getYRot(), p.getXRot()));
        }
        double dx = p.getX() - w[2], dy = p.getY() - w[3], dz = p.getZ() - w[4];
        double moved = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (moved > w[5] + 0.4) {
            report.line(String.format(Locale.ROOT, "WATCH moved %.2f in a tick, at speed %.2f (to %.2f %.2f %.2f)",
                    moved, w[5], p.getX(), p.getY(), p.getZ()));
        }
    }

    /**
     * A dead player (killed during the run, or saved dead by an earlier run) would leave the death screen open and stop
     * the script: respawn at once and report it as an error. The death screen enables its buttons after a delay, the
     * respawn request itself has none ({@link net.minecraft.client.player.LocalPlayer#respawn}).
     */
    private void respawnIfDead() {
        if (mc.player == null || !(mc.screen instanceof DeathScreen) || respawnRequested) {
            return;
        }
        respawnRequested = true;
        report.error("player died (" + describe(mc.screen) + ") at " + position(mc.player) + ", respawning");
        mc.player.respawn();
        mc.setScreen(null);
    }

    /**
     * Presses the held keys again before the player reads its input this tick: opening a screen
     * ({@code KeyMapping.releaseAll}), grabbing the mouse in a focused window ({@code KeyMapping.setAll} polls the
     * physical keys) and real key events overwrite them. In a hold without {@code sprint} it also keeps vanilla's
     * double-tap of forward from sprinting (see {@link #suppressDoubleTapSprint}) and, as a backstop, stops any sprint
     * it finds. Releases the keys if another thread has ended the run.
     */
    private void onClientTickPre(ClientTickEvent.Pre event) {
        turned++;
        keepOffTheMouse();
        if (bench != null) {
            bench.onTickStart(System.nanoTime());
        }
        Hold h = hold;
        if (h == null) {
            return;
        }
        try {
            if (state != State.RUNNING) {
                endHold("run finished");
                return;
            }
            pressKeys(h.keys);
            LocalPlayer player = mc.player;
            if (player != null && h.keys.contains(Script.HoldKey.ATTACK)) {
                if (!h.clicked) {
                    // One click as a press of the key makes, through the game's own input (its events: the debug
                    // probe's Alt + click); then it mines as long as it is held.
                    h.clicked = true;
                    KeyMapping.click(mc.options.keyAttack.getKey());
                }
                mine(player);
            }
            if (player != null && h.keys.contains(Script.HoldKey.DROP) && !h.dropped) {
                // Held keys make no clicks: drop one of the held item once, as one press of the drop key does.
                h.dropped = true;
                if (player.drop(false)) {
                    player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                }
            }
            if (player != null && !h.keys.contains(Script.HoldKey.SPRINT)) {
                suppressDoubleTapSprint(player);
                if (player.isSprinting()) {
                    player.setSprinting(false);
                    h.tally.sprintStopped();
                }
            }
        } catch (Throwable t) {
            report.error("hold " + h.label + ": cannot press the keys", t);
            endHold("failed");
        }
    }

    private void onFrameStart(RenderFrameEvent.Pre event) {
        if (FrameTrace.ON) {
            FrameTrace.frameStart(System.nanoTime());
        }
        LocalPlayer held = mc.player;
        float[] way = turn;
        if (way != null && held != null) {
            double k = Math.min(1, (turned + event.getPartialTick().getGameTimeDeltaPartialTick(false)) / way[4]);
            k = k * k * (3 - 2 * k);
            float yaw = (float) (way[0] + (way[2] - way[0]) * k), pitch = (float) (way[1] + (way[3] - way[1]) * k);
            held.setYRot(yaw);
            held.yRotO = yaw;
            held.setXRot(pitch);
            held.xRotO = pitch;
            if (k >= 1) {
                turn = null;
            }
        }
        if (filming) {
            pendingShot = everyPrefix + String.format(java.util.Locale.ROOT, "%04d", everyCount.merge(everyPrefix, 1, Integer::sum) - 1);
        } else if (everyTicks < 0 && everyTicks != FILM && pendingShot == null) { // a frame each so many parts of a tick
            long at = (long) Math.floor((tick + (double) event.getPartialTick().getGameTimeDeltaPartialTick(false)) * -everyTicks);
            if (at > everyAt) {
                everyMissed += everyAt < 0 ? 0 : (int) (at - everyAt - 1);
                everyAt = at;
                pendingShot = everyPrefix + String.format(java.util.Locale.ROOT, "%04d", everyCount.merge(everyPrefix, 1, Integer::sum) - 1);
            }
        }
        if (!Float.isNaN(heldPitch) && held != null) {
            held.setXRot(heldPitch);
            held.xRotO = heldPitch;
        }
        FrameBench b = bench;
        if (b != null && state == State.RUNNING) {
            try {
                b.onFrameStart(System.nanoTime());
            } catch (Throwable t) {
                report.error("bench frame hook failed", t);
                b.forceFinish();
            }
        }
    }

    private void onFrameEnd(RenderFrameEvent.Post event) {
        if (FrameTrace.ON) {
            FrameTrace.frameEnd(System.nanoTime());
        }
        if (bench != null) {
            bench.onFrameEnd(System.nanoTime());
        }
        if (filming) {
            while (saving.get() > 8) {
                java.util.concurrent.locks.LockSupport.parkNanos(1_000_000);
            }
            filmClock += 1_000_000_000L / 60;
        }
        if (pendingShot == null) {
            return;
        }
        String name = pendingShot;
        int serial = shotSerial;
        pendingShot = null;
        Path file = report.screenshotFile(name);
        try {
            // A file left by an earlier step of the same name would make a failed save look like a success.
            Files.deleteIfExists(file);
            Thread grabThread = Thread.currentThread();
            // The main render target holds the complete frame (world and GUI) until it is blitted to the screen.
            // Screenshot.grab writes <dir>/screenshots/<name> on the IO pool and calls back from there, with
            // "screenshot.failure" if writing failed. If a ScreenshotEvent listener cancels the save, it calls back
            // right away on this thread with the cancel reason instead.
            saving.incrementAndGet();
            Screenshot.grab(report.dir().toFile(), name + ".png", mc.getMainRenderTarget(), message -> {
                saving.decrementAndGet();
                try {
                    onScreenshotResult(name, file, message, Thread.currentThread() == grabThread);
                } catch (Throwable t) {
                    // Never let this escape: Screenshot would call back a second time with "screenshot.failure".
                    report.error("screenshot '" + name + "': cannot check the result", t);
                } finally {
                    shotSaved = serial;
                }
            });
        } catch (Throwable t) {
            report.error("screenshot '" + name + "' failed", t);
            shotSaved = serial;
        }
    }

    /** Any thread: a screenshot callback; failures count as report errors. */
    private void onScreenshotResult(String name, Path file, Component message, boolean cancelled) {
        String text = message.getString();
        if (cancelled || message == ScreenshotEvent.DEFAULT_CANCEL_REASON) {
            report.error("screenshot '" + name + "' cancelled by a ScreenshotEvent listener: " + text);
        } else if (message.getContents() instanceof TranslatableContents tc && tc.getKey().equals(SCREENSHOT_FAILURE_KEY)) {
            report.error("screenshot '" + name + "' could not be saved: " + text);
        } else if (!Files.isRegularFile(file)) {
            report.error("screenshot '" + name + "' reported '" + text + "' but " + file + " does not exist");
        } else {
            report.line("screenshot: " + text);
        }
    }

    private void onScreenOpening(ScreenEvent.Opening event) {
        try {
            if (state != State.FINISHED && event.getNewScreen() instanceof AccessibilityOnboardingScreen) {
                mc.options.onboardingAccessibilityFinished();
                event.setNewScreen(new TitleScreen(true));
                report.line("replaced the accessibility onboarding screen with the title screen");
            }
        } catch (Throwable t) {
            report.error("screen hook failed", t);
        }
    }

    /** Writes every chat line to the report and hands it to a running {@code waitfor} step. */
    private void onChat(ClientChatReceivedEvent event) {
        try {
            String kind = event instanceof ClientChatReceivedEvent.System system
                    ? (system.isOverlay() ? "OVERLAY" : "SYSTEM") : "CHAT";
            String text = event.getMessage().getString().replace("\r", "").replace("\n", "\n    ");
            String line = kind + (event.isCanceled() ? " (canceled)" : "") + ": " + text;
            report.line(line);
            WaitFor w = waitFor;
            if (w != null && w.match == null && w.pattern.matcher(line).find()) {
                w.match = line;
            }
        } catch (Throwable t) {
            report.error("chat hook failed", t);
        }
    }

    /** The game is stopping without the harness having asked for it (window closed, crash handling). */
    private void onGameShuttingDown(GameShuttingDownEvent event) {
        State from = claimFinish();
        if (from == null) {
            return;
        }
        configOverrides.restore(report);
        try {
            writeSummary("aborted: game shut down externally", from, true);
        } catch (Throwable t) {
            report.error("cannot write summary", t);
        }
        report.raw("END");
        report.close();
    }

    // ---- states ------------------------------------------------------------------------------------------------

    private void tickBoot() {
        Screen screen = mc.screen;
        if (screen instanceof LoadingErrorScreen && screen != lastErrorScreen) {
            lastErrorScreen = screen;
            String label = FMLTranslations.parseMessage("fml.button.continue.launch");
            Button proceed = findButton(screen, b -> b.getMessage().getString().equals(label));
            if (proceed == null) {
                report.error("mod loading failed: " + describe(screen));
                writeLoadingIssues();
                finish("aborted: mod loading failed");
            } else {
                report.line("WARNING: mod loading warnings shown, continuing");
                writeLoadingIssues();
                pressLater(proceed);
            }
            return;
        }
        if (screen instanceof TitleScreen && mc.getOverlay() == null && advance(State.BOOT, State.LOADING)) {
            report.line("title screen reached");
            mc.tell(this::launchWorld);
        }
    }

    /**
     * Queued task: open the autotest world, creating it first if needed; or, with the system property
     * {@code tremor.autotest.server} ({@code host:port}), join that server instead (the multiplayer test,
     * {@code tools/mp-test.sh}).
     */
    private void launchWorld() {
        launchRan = true;
        String server = System.getProperty("tremor.autotest.server", "").strip();
        if (!server.isEmpty()) {
            report.line("connecting to server " + server);
            ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(server),
                    new ServerData("tremor autotest", server, ServerData.Type.OTHER), false, null);
            return;
        }
        try {
            String name = config.world();
            LevelStorageSource source = mc.getLevelSource();
            boolean exists = false;
            if (source.levelExists(name)) {
                try (LevelStorageSource.LevelStorageAccess access = source.createAccess(name)) {
                    if (config.fresh() || !access.hasWorldData()) {
                        report.line("deleting world folder " + source.getLevelPath(name).toAbsolutePath()
                                + (config.fresh() ? " (fresh)" : " (no level data)"));
                        access.deleteLevel();
                    } else {
                        exists = true;
                    }
                }
            }
            if (exists) {
                report.line("opening world " + source.getLevelPath(name).toAbsolutePath());
                mc.createWorldOpenFlows().openWorld(name, () -> {
                    launchFailed = true;
                    mc.setScreen(new TitleScreen());
                });
            } else {
                report.line("creating world " + source.getLevelPath(name).toAbsolutePath() + ": creative, peaceful, "
                        + "commands on, normal preset, seed " + config.seed() + (config.structures() ? ", structures, " : ", no structures, ")
                        + "doDaylightCycle/doWeatherCycle/doMobSpawning false");
                mc.createWorldOpenFlows().createFreshLevel(name, levelSettings(name),
                        new WorldOptions(config.seed(), config.structures(), false), WorldPresets::createNormalWorldDimensions,
                        new TitleScreen());
            }
        } catch (Throwable t) {
            launchFailed = true;
            report.error("cannot open world '" + config.world() + "'", t);
        }
    }

    private static LevelSettings levelSettings(String name) {
        GameRules rules = new GameRules();
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
        return new LevelSettings(name, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules,
                WorldDataConfiguration.DEFAULT);
    }

    private void tickLoading() {
        if (!launchRan) {
            return;
        }
        if (mc.level != null && mc.player != null) {
            if (mc.screen == null) {
                if (advance(State.LOADING, State.SETTLING)) {
                    report.line("joined the world (" + worldInfo() + ") at " + position(mc.player) + ", waiting for terrain");
                }
            } else if (++inWorldScreenTicks == STUCK_SCREEN_TICKS) {
                report.error("screen " + describe(mc.screen) + " still open after joining, closing it");
                mc.setScreen(null);
            }
            return;
        }
        Screen screen = mc.screen;
        if (launchFailed || screen instanceof TitleScreen || screen instanceof DisconnectedScreen
                || screen instanceof AlertScreen || screen instanceof DatapackLoadFailureScreen
                || screen instanceof RecoverWorldDataScreen) {
            report.error("world loading failed" + (screen != null ? ", screen " + describe(screen) : ""));
            finish("aborted: world loading failed");
            return;
        }
        if ((screen instanceof ConfirmScreen || screen instanceof BackupConfirmScreen) && screen != lastConfirmed) {
            lastConfirmed = screen;
            Button button = null;
            for (String key : CONFIRM_KEYS) {
                button = findButton(screen, b -> b.getMessage().getContents() instanceof TranslatableContents tc
                        && tc.getKey().equals(key));
                if (button != null) {
                    break;
                }
            }
            if (button == null || ++confirms > MAX_AUTO_CONFIRMS) {
                report.error("cannot get past " + describe(screen));
                finish("aborted: world loading blocked");
                return;
            }
            report.line("auto-confirming " + describe(screen) + " with '" + button.getMessage().getString() + "'");
            pressLater(button);
        }
    }

    private void tickSettling() {
        if (lostWorld()) {
            return;
        }
        releaseMouse();
        if (!settled) {
            settleTicks++;
            if (terrainReady()) {
                settled = true;
                report.line("terrain ready after " + settleTicks + " ticks (" + terrainStats() + ")");
            } else if (settleTicks >= SETTLE_TIMEOUT_TICKS) {
                settled = true;
                report.line("WARNING: terrain not ready after " + settleTicks + " ticks (" + terrainStats()
                        + "), starting anyway");
            }
            return;
        }
        if (++settleExtra >= SETTLE_EXTRA_TICKS && advance(State.SETTLING, State.RUNNING)) {
            report.line("running script: " + script.steps().size() + " steps");
            // Told here, not in the header: a pack's pipeline exists only once a world is being drawn.
            report.line("shader pack: " + (tremor.client.render.ShaderPack.active() ? "in use" : "none"));
        }
    }

    private void tickRunning() {
        if (lostWorld()) {
            return;
        }
        releaseMouse();
        if (steer != 0 && mc.player != null && mc.level != null) {
            // A walker's eyes along the lair's way: toward a point a few steps on, turned to it a part of the way a tick.
            // Against something for a while (its jump did not take it over), it makes for the way's very next point
            // for a little, as a player steps back onto the way.
            pinned = mc.player.horizontalCollision ? pinned + 1 : pinned > 0 && pinned < 100 ? pinned - 1 : pinned;
            if (pinned == 8) {
                pinned = 115;
            }
            double[] to = steer >= 2 ? null : tremor.client.lair.WorldLairClient.ahead(mc.level, mc.player.getX(),
                    mc.player.getY(), mc.player.getZ(), steer > 0, pinned > 100 ? 1 : 4);
            if (steer == 3) { // lookat path: toward its points in turn, each passed within 0.6 blocks across
                while (pathAt < path.length && Math.hypot(path[pathAt][0] - mc.player.getX(), path[pathAt][1] - mc.player.getZ()) < 0.6) {
                    pathAt++;
                }
                if (pathAt >= path.length) {
                    steer = 0;
                    report.line("lookat path: past its last point at " + position(mc.player));
                } else {
                    to = new double[]{path[pathAt][0], mc.player.getEyeY() - 0.6, path[pathAt][1]};
                }
            }
            if (pinned > 100 && --pinned == 100) {
                pinned = 0;
            }
            if (steer == 2) {
                // The nearest small one of a lair: where a player turns when one comes up beside them.
                net.minecraft.world.entity.Entity mini = null;
                for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
                    if (e instanceof tremor.lair.MiniTremor && (mini == null || e.distanceToSqr(mc.player)
                            < mini.distanceToSqr(mc.player))) {
                        mini = e;
                    }
                }
                to = mini == null ? null : new double[]{mini.getX(), mini.getY() + 0.5, mini.getZ()};
            }
            if (to != null) {
                double dx = to[0] - mc.player.getX(), dy = to[1] - mc.player.getEyeY(), dz = to[2] - mc.player.getZ();
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
                float turn = net.minecraft.util.Mth.wrapDegrees(yaw - mc.player.getYRot());
                look(mc.player, mc.player.getYRot() + net.minecraft.util.Mth.clamp(turn, steer == 3 ? -30 : -14, steer == 3 ? 30 : 14),
                        mc.player.getXRot() + net.minecraft.util.Mth.clamp((steer == 2 ? pitch : pitch * 0.7f)
                                - mc.player.getXRot(), -6, 6));
                if (steer != 2 && mc.player.horizontalCollision && mc.player.onGround()) {
                    mc.player.jumpFromGround(); // up a step, as a player taps jump (the harness keeps auto-jump off)
                }
            }
        }
        // A frame of the sparse film, unless a screenshot step's own frame is waiting (it is never displaced).
        if (everyTicks > 0 && tick % everyTicks == 0 && pendingShot == null) {
            int n = everyCount.merge(everyPrefix, 1, Integer::sum) - 1;
            pendingShot = everyPrefix + String.format(java.util.Locale.ROOT, "%04d", n);
        }
        if (current != null) {
            stepTicks++;
            boolean done;
            try {
                done = continueStep(current);
            } catch (Throwable t) {
                report.error("step at line " + current.line() + " failed", t);
                abortStep();
                done = true;
            }
            if (!done) {
                return;
            }
            current = null;
            if (state == State.FINISHED) {
                return;
            }
        }
        if (stepIndex >= script.steps().size()) {
            finish("completed (end of script)");
            return;
        }
        Script.Step step = script.steps().get(stepIndex++);
        executed++;
        report.line("STEP " + stepIndex + "/" + script.steps().size() + " (line " + step.line() + "): " + step.source());
        stepTicks = 0;
        try {
            if (!startStep(step)) {
                current = step;
            }
        } catch (Throwable t) {
            report.error("step at line " + step.line() + " failed", t);
            abortStep();
        }
    }

    // ---- steps -------------------------------------------------------------------------------------------------

    /** Runs or starts a step; returns {@code true} if it is already complete. */
    private boolean startStep(Script.Step step) {
        LocalPlayer player = mc.player;
        switch (step.kind()) {
            case WAIT -> {
                waitLeft = step.number();
                return waitLeft == 0;
            }
            case WAITCHUNKS -> {
                resetTerrainWatch();
                return false;
            }
            case CMD -> player.connection.sendCommand(step.text());
            case TINT -> tremor.client.render.DeformationRenderer.tintCopies(step.number() == 1);
            case PROBE -> report.line(step.text().startsWith("advancements") ? AdvancementView.show(step.text())
                    : step.text().startsWith("lang-") ? AdvancementView.lang(step.text().substring("lang-".length()))
                    : tremor.client.ProbeTool.dev(step.text()));
            case CRAFT -> report.line(craft(step.text()));
            case SOUNDS -> {
                sounds = step.number() == 1;
                report.line("sounds: " + (sounds ? "reported" : "no longer reported"));
            }
            case POPS -> {
                String totals = tremor.client.render.DeformationRenderer.watchPops(
                        step.number() == 1 ? report::line : null);
                report.line(step.number() == 1 ? "pops: watching" : "pops: " + totals);
            }
            case STILL -> mc.setScreen(step.number() == 1 ? new Still() : null);
            case WHOLE -> tremor.core.depth.DepthFilm.whole = step.number() == 1;
            case HUD -> {
                mc.options.hideGui = step.number() == 0;
                if (mc.getDebugOverlay().showDebugScreen() != (step.number() == 2)) {
                    mc.getDebugOverlay().toggleOverlay();
                }
            }
            case VIEW -> {
                mc.options.setCameraType(net.minecraft.client.CameraType.values()[(int) step.number()]);
                cameraDistance = step.yaw();
            }
            case LOOK -> {
                turn = null;
                look(player, step.yaw(), step.pitch());
            }
            case TURN -> {
                turned = 0;
                turn = new float[]{player.getYRot(), player.getXRot(),
                        player.getYRot() + net.minecraft.util.Mth.wrapDegrees(step.yaw() - player.getYRot()), step.pitch(), step.number()};
            }
            case PITCH -> heldPitch = step.text().equals("off") ? Float.NaN : step.pitch();
            case LOOKAT -> {
                if (step.text().startsWith("under ")) {
                    underDepth(player, step.text());
                    break;
                }
                String[] xyz = step.text().split(" ");
                if (step.text().startsWith("path ")) {
                    String[] points = step.text().substring(5).split(" ");
                    path = new double[points.length][];
                    for (int i = 0; i < points.length; i++) {
                        String[] xz = points[i].split(",");
                        path[i] = new double[]{Double.parseDouble(xz[0]), Double.parseDouble(xz[1])};
                    }
                    pathAt = 0;
                    steer = 3;
                    report.line("lookat path of " + points.length + " points from " + position(player));
                    break;
                }
                if (step.text().startsWith("lair ")) {
                    steer = step.text().endsWith(" in") ? 1 : step.text().endsWith("out") ? -1
                            : step.text().endsWith("mini") ? 2 : 0;
                    report.line("lookat " + step.text() + "; " + tremor.client.lair.WorldLairClient.cost());
                    break;
                }
                if (step.text().equals("oil")) {
                    // The Depth's oil after the swimmer in its tunnels: the camera on its head (perf-same-oil.txt).
                    var oil = tremor.client.depth.DepthClient.oil();
                    if (!oil.on()) {
                        report.line("lookat oil: no oil after anyone");
                        break;
                    }
                    xyz = new String[]{String.valueOf(oil.x()), String.valueOf(oil.y()), String.valueOf(oil.z())};
                }
                if (step.text().equals("depth")) {
                    // The tip of the Depth's creature's head where it is drawn now (depth-loading.txt).
                    double t = tremor.client.depth.DepthClient.time(0);
                    if (!(t >= 0)) {
                        report.line("lookat depth: not in the Depth");
                        break;
                    }
                    var head = tremor.client.depth.DepthClient.pose(t, 0);
                    xyz = new String[]{String.valueOf(head.x()), String.valueOf(head.y()), String.valueOf(head.z())};
                }
                if (step.text().equals("mirage")) {
                    // A film's camera on the wasteland's mirage piece nearest the player (its places are random).
                    double[] at = tremor.client.render.MirageRenderer.nearest(player.getX(), player.getZ());
                    if (at == null) {
                        report.line("lookat mirage: none shown");
                        break;
                    }
                    xyz = new String[]{String.valueOf(at[0]), String.valueOf(at[1]), String.valueOf(at[2])};
                }
                if (step.text().equals("tremor")) {
                    // A film's camera on a tremor whose way the script cannot know (the ritual's huge one).
                    tremor.client.ClientTremor.RenderState biggest = null;
                    for (tremor.client.ClientTremor.RenderState state : tremor.client.ClientTremor.renderStates(mc.level, 0)) {
                        if (biggest == null || state.params().amplitude() > biggest.params().amplitude()) {
                            biggest = state;
                        }
                    }
                    if (biggest == null) {
                        break;
                    }
                    tremor.core.math.Vec3 c = biggest.frame().center();
                    xyz = new String[]{String.valueOf(c.x()), String.valueOf(c.y() + biggest.params().amplitude() / 2),
                            String.valueOf(c.z())};
                }
                double dx = Double.parseDouble(xyz[0]) - player.getX();
                double dy = Double.parseDouble(xyz[1]) - player.getEyeY();
                double dz = Double.parseDouble(xyz[2]) - player.getZ();
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
                look(player, yaw, pitch);
            }
            case HOLD -> {
                hold = new Hold(step, player.position());
                pressKeys(step.keys());
                // Whether the player could walk is judged when the hold ends, from what it did on every tick.
                report.line("hold " + step.text() + ": pressed for " + step.number() + " ticks at " + position(player));
                return false;
            }
            case PRESS -> {
                pressKeys(step.keys());
                report.line("press " + step.text() + ": down until released, at " + position(player));
            }
            case RELEASE -> {
                releaseMovementKeys();
                report.line("release: movement keys released at " + position(player));
            }
            case GRAPHICS -> {
                // Same as the video settings screen: set the option, then rebuild the level renderer's targets.
                mc.options.graphicsMode().set(switch (step.text()) {
                    case "fast" -> GraphicsStatus.FAST;
                    case "fabulous" -> GraphicsStatus.FABULOUS;
                    default -> GraphicsStatus.FANCY;
                });
                mc.levelRenderer.allChanged();
                report.line("graphics: " + mc.options.graphicsMode().get());
            }
            case RENDER -> {
                mc.options.renderDistance().set(step.number());
                report.line("render distance: " + mc.options.getEffectiveRenderDistance() + " chunks");
            }
            case FPS -> {
                // The option stores steps of 10 and maps anything else (Script only lets multiples of 10 through)
                // down; the window's limit is what the render loop uses, so report that one.
                int requested = step.number();
                mc.options.framerateLimit().set(requested);
                int applied = mc.getWindow().getFramerateLimit();
                if (applied == requested) {
                    report.line("fps limit: " + fpsLabel(applied));
                } else {
                    report.line("WARNING: fps limit: " + fpsLabel(applied) + " applied, " + fpsLabel(requested)
                            + " requested (option value " + fpsLabel(mc.options.framerateLimit().get()) + ")");
                }
            }
            case BENCH -> {
                bench = new FrameBench(step.text(), step.number());
                return false;
            }
            case SCREENSHOT -> {
                report.line("screenshot -> " + report.screenshotFile(step.text()));
                shotSerial++;
                pendingShot = step.text();
                return false;
            }
            case EVERY -> {
                if (everyTicks > 0) { // how long it really took: a clip made of it keeps the game's pace
                    report.line(String.format(java.util.Locale.ROOT, "film %s: %d frames in %.2f s", everyPrefix,
                            everyCount.getOrDefault(everyPrefix, 0) - everyFirst, (System.nanoTime() - everySince) / 1e9));
                }
                if (filming) {
                    filming = false;
                    // The game's clock goes on from where the film left it, or the game would hurry after the lost time.
                    var clock = realClock;
                    long behind = clock.getAsLong() - filmClock;
                    net.minecraft.Util.timeSource = () -> clock.getAsLong() - behind;
                    int n = everyCount.getOrDefault(everyPrefix, 0) - everyFirst;
                    report.line(String.format(java.util.Locale.ROOT, "film %s: %d frames in %.2f s", everyPrefix, n, n / 60.0));
                } else if (everyTicks < 0 && everyTicks != FILM) { // as long as the game would have it, however slowly it ran
                    int n = everyCount.getOrDefault(everyPrefix, 0) - everyFirst;
                    report.line(String.format(java.util.Locale.ROOT, "film %s: %d frames in %.2f s", everyPrefix, n, n / (-everyTicks * 20.0)));
                    if (everyMissed > 0) {
                        report.error("film " + everyPrefix + ": " + everyMissed + " frames missed, run the game slower (cmd tick rate 4)");
                    }
                }
                everyAt = -1;
                everyMissed = 0;
                everyTicks = step.number();
                everyPrefix = step.text();
                everyFirst = everyCount.getOrDefault(everyPrefix, 0);
                everySince = System.nanoTime();
                if (everyTicks == FILM && System.getenv("TREMOR_AUTOTEST_SOUND") == null) {
                    mc.getWindow().setWidth(1920); // the picture whole, whatever the title bar leaves of the screen
                    mc.getWindow().setHeight(1080);
                    mc.resizeDisplay();
                    realClock = net.minecraft.Util.timeSource;
                    filmClock = realClock.getAsLong();
                    net.minecraft.Util.timeSource = () -> filmClock;
                    filming = true;
                }
                if (everyTicks != 0) {
                    report.line("film " + everyPrefix + " from frame " + everyFirst + recorded());
                }
            }
            case LOG -> {
                report.line("LOG: " + step.text());
                FrameTrace.section(step.text());
            }
            case CONFIG -> {
                try {
                    report.line(configOverrides.apply(Script.ConfigPath.parse(step.text()), step.value()));
                } catch (IllegalArgumentException e) {
                    report.error("script line " + step.line() + ": " + e.getMessage() + " [" + step.source() + "]");
                }
            }
            case WAITMINI -> {
                return false;
            }
            case WAITFOR -> {
                // Script.parse has compiled the regex once already, so this cannot fail.
                waitFor = new WaitFor(Script.waitforPattern(step.text()));
                return false;
            }
            case QUIT -> finish("completed (quit at line " + step.line() + ")");
            case INVALID -> report.error("script line " + step.line() + ": " + step.text() + " [" + step.source() + "]");
        }
        return true;
    }

    /** Advances a blocking step by one tick; returns {@code true} when it is complete. */
    private boolean continueStep(Script.Step step) {
        switch (step.kind()) {
            case WAIT -> {
                return --waitLeft <= 0;
            }
            case HOLD -> {
                Hold h = hold;
                if (h == null) {
                    // Ended by the pre-tick handler.
                    return true;
                }
                h.sample(mc.player, mc.screen != null);
                if (h.tally.ticks() < h.total) {
                    return false;
                }
                endHold(null);
                return true;
            }
            case WAITCHUNKS -> {
                if (terrainReady()) {
                    report.line("waitchunks: ready after " + stepTicks + " ticks (" + terrainStats() + ")");
                    return true;
                }
                if (stepTicks >= step.number()) {
                    report.line("WARNING: waitchunks timed out after " + stepTicks + " ticks (" + terrainStats() + ")");
                    return true;
                }
                return false;
            }
            case BENCH -> {
                FrameBench b = bench;
                b.onTick();
                if (!b.isDone() && stepTicks > b.ticks + BENCH_STALL_TICKS) {
                    report.error("bench '" + b.label + "': frames stopped arriving, cutting it short");
                    b.forceFinish();
                }
                if (b.isDone()) {
                    bench = null;
                    writeBench(b.result(), true);
                    return true;
                }
                return false;
            }
            case WAITMINI -> {
                int age = Integer.parseInt(step.text());
                tremor.lair.MiniTremor near = null;
                for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
                    // Up at that tick and within a blow's reach (one a step beyond it was missed).
                    if (e instanceof tremor.lair.MiniTremor m && mc.player != null && m.state() == tremor.lair.MiniTremor.UP
                            && m.stateAge() >= age && m.stateAge() <= age + 1 && mc.player.canInteractWithEntity(m, -0.3)
                            && (near == null || m.distanceTo(mc.player) < near.distanceTo(mc.player))) {
                        near = m;
                    }
                }
                if (near != null) {
                    // Eyes on it, so that a blow struck next lands on it (a turning camera missed it).
                    double dx = near.getX() - mc.player.getX(), dz = near.getZ() - mc.player.getZ();
                    double dy = near.getY() + 0.5 - mc.player.getEyeY();
                    look(mc.player, (float) Math.toDegrees(Math.atan2(-dx, dz)),
                            (float) Math.toDegrees(-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
                    report.line("PASS waitmini " + age + " after " + stepTicks + " ticks: a small one up at tick "
                            + near.stateAge() + " of its rise");
                    return true;
                }
                if (stepTicks >= step.number()) {
                    report.error("FAIL waitmini " + age + " after " + step.number() + " ticks");
                    return true;
                }
                return false;
            }
            case WAITFOR -> {
                WaitFor w = waitFor;
                if (w.match != null) {
                    waitFor = null;
                    report.line("PASS waitfor /" + step.text() + "/ after " + stepTicks + " ticks: " + w.match);
                    return true;
                }
                if (stepTicks >= step.number()) {
                    waitFor = null;
                    report.error("FAIL waitfor /" + step.text() + "/ after " + step.number() + " ticks");
                    return true;
                }
                return false;
            }
            case SCREENSHOT -> {
                if (shotSaved == shotSerial) {
                    return true;
                }
                if (stepTicks >= SCREENSHOT_TIMEOUT_TICKS) {
                    pendingShot = null;
                    report.error("screenshot '" + step.text() + "' not saved within " + SCREENSHOT_TIMEOUT_TICKS + " ticks");
                    return true;
                }
                return false;
            }
            default -> {
                return true;
            }
        }
    }

    /**
     * {@code lookat under <u> <gap>}: the player put {@code gap} blocks straight below the Depth's creature's skin,
     * under its line {@code u} blocks back from its head's tip, as the body is drawn (the creature between the noon sun
     * and them, for its shadow).
     */
    private void underDepth(net.minecraft.client.player.LocalPlayer player, String text) {
        var pose = tremor.client.render.DepthRenderer.shown();
        if (pose == null) {
            report.line("lookat under: the creature is not drawn");
            return;
        }
        String[] a = text.split(" ");
        double u = Double.parseDouble(a[1]), gap = Double.parseDouble(a[2]);
        double[] f = pose.f(), up = pose.up(), side = pose.side();
        double[] bendV = tremor.client.depth.DepthClient.bendV(), bendW = tremor.client.depth.DepthClient.bendW();
        double x = pose.x() - u * f[0], y = pose.y() - u * f[1], z = pose.z() - u * f[2];
        for (int down = 0; down < 400; down++, y -= 1) {
            double rx = x - pose.x(), ry = y - pose.y(), rz = z - pose.z();
            double bu = -(rx * f[0] + ry * f[1] + rz * f[2]);
            int slice = Math.max(0, Math.min(tremor.core.depth.DepthBody.LENGTH - 1, (int) bu));
            double bv = rx * up[0] + ry * up[1] + rz * up[2] - bendV[slice];
            double bw = rx * side[0] + ry * side[1] + rz * side[2] - bendW[slice];
            if (tremor.core.depth.DepthBody.outside(bu, bv, bw) > gap) {
                break;
            }
        }
        player.connection.sendCommand(String.format(Locale.ROOT, "tp @s %.2f %.2f %.2f", x, y, z));
        report.line(String.format(Locale.ROOT, "lookat under: put at %.1f %.1f %.1f, %.0f below the skin %.0f back from the tip",
                x, y, z, gap, u));
    }

    private void abortStep() {
        endHold("step failed");
        waitFor = null;
        pendingShot = null;
        FrameBench b = bench;
        bench = null;
        if (b != null) {
            b.forceFinish();
            writeBench(b.result(), true);
        }
    }

    // ---- movement keys -----------------------------------------------------------------------------------------

    private void pressKeys(Set<Script.HoldKey> keys) {
        for (Script.HoldKey key : keys) {
            if ((key == Script.HoldKey.SWAP || key == Script.HoldKey.CLICK) && !mapping(key).isDown()) {
                // A click of these keys is acted on, not their being held: one press, one click.
                KeyMapping.click(mapping(key).getKey());
            }
            mapping(key).setDown(true);
        }
    }

    /** How far into its recording the game's sound is now (it is written as it plays); nothing without one. */
    private static String recorded() {
        try (var wav = new java.io.RandomAccessFile("sound.wav", "r")) {
            return System.getenv("TREMOR_AUTOTEST_SOUND") == null ? "" : String.format(java.util.Locale.ROOT, ", sound at %.2f s", wav.length() / 4.0 / 44100);
        } catch (java.io.IOException e) {
            return "";
        }
    }

    /** Releases every key a hold can press and stops sprinting, which vanilla keeps up while forward stays pressed. */
    private void releaseMovementKeys() {
        for (Script.HoldKey key : Script.HoldKey.values()) {
            mapping(key).setDown(false);
        }
        if (mc.player != null) {
            mc.player.setSprinting(false);
        }
    }

    /**
     * One tick of a held left button on the block under the crosshair, as {@code Minecraft.continueAttack} does: that
     * one only mines while the window holds the mouse, which an unattended test window usually does not.
     */
    private void mine(LocalPlayer player) {
        if (mc.gameMode == null || mc.level == null || mc.screen != null
                || tremor.client.depth.DepthClient.here() && tremor.depth.Depth.lampInHand(player) // the lamp shines, never mines
                || !(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit)
                || hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK
                || mc.level.getBlockState(hit.getBlockPos()).isAir()
                || tremor.client.hollow.cut.MembraneClient.aimed()) { // a membrane before it is cut, never mined
            return;
        }
        // The game's own held attack asks its click event first, and mines nothing if a listener takes the click (a
        // finger of a lair's grip before the block: GripTouch). Without it the test mined the block behind a finger
        // (the heart, its stalk), a hit at the heart that began a raid and closed the crack it was striking.
        var input = net.neoforged.neoforge.client.ClientHooks.onClickInput(0, mc.options.keyAttack,
                net.minecraft.world.InteractionHand.MAIN_HAND);
        if (input.isCanceled()) {
            if (input.shouldSwingHand()) {
                mc.particleEngine.addBlockHitEffects(hit.getBlockPos(), hit);
                player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            }
            return;
        }
        if (mc.gameMode.continueDestroyBlock(hit.getBlockPos(), hit.getDirection()) && input.shouldSwingHand()) {
            mc.particleEngine.addBlockHitEffects(hit.getBlockPos(), hit); // as the game's own held attack does
            player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        }
    }

    private KeyMapping mapping(Script.HoldKey key) {
        Options options = mc.options;
        return switch (key) {
            case FORWARD -> options.keyUp;
            case BACK -> options.keyDown;
            case LEFT -> options.keyLeft;
            case RIGHT -> options.keyRight;
            case JUMP -> options.keyJump;
            case SNEAK -> options.keyShift;
            case SPRINT -> options.keySprint;
            case ATTACK -> options.keyAttack;
            case DROP -> options.keyDrop;
            case USE -> options.keyUse;
            case PROBE_ADD -> tremor.client.ProbeTool.ADD;
            case SWAP -> options.keySwapOffhand;
            case CLICK -> tremor.client.echo.EchoView.CLICK;
        };
    }

    /**
     * Ends the running hold, if any: releases the keys, reports where the player got to and what it did, then warns
     * about whatever kept the hold from walking as asked (see {@link HoldTally#warnings()}).
     */
    private void endHold(String earlyReason) {
        Hold h = hold;
        if (h == null) {
            return;
        }
        hold = null;
        try {
            releaseMovementKeys();
            LocalPlayer player = mc.player;
            int ticks = h.tally.ticks();
            report.line("hold " + h.label + ": released after " + (ticks < h.total ? ticks + " of " : "")
                    + h.total + " ticks" + (earlyReason != null ? " (" + earlyReason + ")" : "")
                    + (player != null ? " at " + position(player) + "; " + h.moved(player) : ", no player")
                    + "; " + h.tally.summary());
            for (String warning : h.tally.warnings()) {
                report.line("WARNING: hold " + h.label + ": " + warning);
            }
        } catch (Throwable t) {
            report.error("hold " + h.label + ": cannot release the keys", t);
        }
    }

    /**
     * Vanilla's double-tap of forward ({@code LocalPlayer.aiStep}): a rising edge of forward impulse on the ground
     * opens a 7-tick window in {@code sprintTriggerTime}, and another rising edge inside it starts sprinting. Two holds
     * with forward a few ticks apart are such a double tap. Zeroing the window before the player ticks (this runs in
     * {@link ClientTickEvent.Pre}, before {@code tickEntities}) makes every rising edge only open it again.
     * <p>
     * The field is protected, so it is reached by reflection on its Mojang name (the runtime names in NeoForge 1.21.1),
     * resolved once. If that fails, the runner reports it once and only the backstop in {@link #onClientTickPre}
     * remains, which stops such a sprint a tick late.
     */
    private void suppressDoubleTapSprint(LocalPlayer player) {
        if (!sprintTriggerResolved) {
            sprintTriggerResolved = true;
            try {
                Field field = LocalPlayer.class.getDeclaredField(SPRINT_TRIGGER_FIELD);
                field.setAccessible(true);
                sprintTriggerTime = field;
            } catch (ReflectiveOperationException | RuntimeException e) {
                reportSprintTriggerUnavailable(e);
            }
        }
        Field field = sprintTriggerTime;
        if (field == null) {
            return;
        }
        try {
            field.setInt(player, 0);
        } catch (ReflectiveOperationException | RuntimeException e) {
            sprintTriggerTime = null;
            reportSprintTriggerUnavailable(e);
        }
    }

    private void reportSprintTriggerUnavailable(Throwable e) {
        report.line("WARNING: cannot reset LocalPlayer." + SPRINT_TRIGGER_FIELD + " (" + e + "): a double tap of "
                + "forward can sprint for one tick in a hold without sprint before the harness stops it; such ticks "
                + "show up as hold warnings");
    }

    /** A running {@code hold} step: its keys, where it started and what the player did on the ticks so far. */
    private static final class Hold {
        final String label;
        final Set<Script.HoldKey> keys;
        final int total;
        final Vec3 start;
        final HoldTally tally;
        /** A held drop key has dropped its one item; a held attack key has made its one click. */
        boolean dropped;
        boolean clicked;

        Hold(Script.Step step, Vec3 start) {
            this.label = step.text();
            this.keys = step.keys();
            this.total = step.number();
            this.start = start;
            this.tally = new HoldTally(keys);
        }

        /** Counts one held tick, after the player has moved. */
        void sample(LocalPlayer player, boolean screen) {
            tally.sample(player == null ? null : new HoldTally.TickState(player.isSprinting(),
                    player.isShiftKeyDown(), player.onGround(), player.getAbilities().flying, player.isSpectator()),
                    screen);
        }

        String moved(LocalPlayer player) {
            Vec3 d = player.position().subtract(start);
            return String.format(Locale.ROOT, "moved %.2f blocks horizontally (dx %.2f, dz %.2f), dy %.2f",
                    Math.sqrt(d.x * d.x + d.z * d.z), d.x, d.z, d.y);
        }
    }

    /** The {@code still} step's screen: it pauses the game as any screen does, and draws nothing over it. */
    private static final class Still extends Screen {
        Still() {
            super(net.minecraft.network.chat.Component.empty());
        }

        @Override
        public void renderBackground(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        }
    }

    /** A running {@code waitfor} step: its regex and the first chat line, as reported, that matched it. */
    private static final class WaitFor {
        final Pattern pattern;
        String match;

        WaitFor(Pattern pattern) {
            this.pattern = pattern;
        }
    }

    private static void look(LocalPlayer player, float yaw, float pitch) {
        player.setYRot(yaw);
        player.setXRot(pitch);
        player.yRotO = yaw;
        player.xRotO = pitch;
        player.yHeadRot = yaw;
        player.yHeadRotO = yaw;
        player.yBodyRot = yaw;
        player.yBodyRotO = yaw;
        player.yBob = yaw;
        player.yBobO = yaw;
        player.xBob = pitch;
        player.xBobO = pitch;
    }

    /** @param withContext add the game context line; only on the client thread, other threads must not touch the game */
    private void writeBench(FrameBench.Result r, boolean withContext) {
        benchCount++;
        report.line(String.format(Locale.ROOT, "BENCH %s: %d ticks, %d frames in %.2f s%s", r.label(), r.ticks(),
                r.frames(), r.seconds(), r.incomplete() ? " (INCOMPLETE)" : ""));
        report.raw(String.format(Locale.ROOT, "  avg fps     %.1f", r.avgFps()));
        report.raw(String.format(Locale.ROOT, "  frame ms    mean %.2f | p50 %.2f | p95 %.2f | p99 %.2f | max %.2f",
                r.meanMs(), r.p50Ms(), r.p95Ms(), r.p99Ms(), r.maxMs()));
        report.raw(String.format(Locale.ROOT, "  renderer    frames %d | avg %.3f ms/frame (%.3f working it out, %.3f to the GPU) | avg copies %.1f | avg vertices %.1f",
                r.renderer().frames(), r.renderer().avgMillis(), RenderStats.avgPrepareMillis(),
                RenderStats.avgUploadMillis(),
                r.renderer().avgCopies(), r.renderer().avgVertices()));
        report.raw(String.format(Locale.ROOT, "  columns     avg %.0f heights evaluated | avg %.0f drawn raised",
                RenderStats.avgEvaluated(), RenderStats.avgRaised()));
        report.raw("  parts       " + RenderStats.breakdown());
        report.raw("  worst       " + r.worst());
        report.raw("  server      " + r.server());
        RenderStats.Motion motion = r.renderer().motion();
        if (motion.frames() > 0) {
            report.raw(String.format(Locale.ROOT,
                    "  motion      frames %d | speed %.2f b/s | cv %.3f | p01 %.2f | p99 %.2f | max %.2f | frame-to-frame"
                            + " change p99 %.3f, max %.3f (x mean)",
                    motion.frames(), motion.meanSpeed(), motion.cv(), motion.p01(), motion.p99(), motion.max(),
                    motion.jumpP99(), motion.jumpMax()));
        }
        if (withContext) {
            Window window = mc.getWindow();
            String context = "  context     window " + window.getWidth() + "x" + window.getHeight()
                    + " | render distance " + mc.options.getEffectiveRenderDistance()
                    + " | hud " + (mc.options.hideGui ? "off" : "on");
            if (mc.level != null && mc.player != null) {
                context += " | " + terrainStats() + " | " + position(mc.player);
            }
            report.raw(context);
        }
        report.csv(r.csvRow());
    }

    // ---- terrain -----------------------------------------------------------------------------------------------

    private void resetTerrainWatch() {
        stableTicks = 0;
        lastChunks = -1;
        lastSections = -1;
    }

    /**
     * Called once per tick: {@code true} once neither the loaded chunk count nor the number of visible meshed sections
     * has changed for {@link #TERRAIN_STABLE_TICKS} ticks and the section mesher's queue is empty right now. Chunks
     * stream in batches every tick until the view distance is filled, so a pause means the server is done sending;
     * the mesher only has to be idle at the end, so occasional re-meshing (fluids, block updates) does not block.
     */
    private boolean terrainReady() {
        int chunks = mc.level.getChunkSource().getLoadedChunksCount();
        int sections = mc.levelRenderer.countRenderedSections();
        if (chunks == 0 || chunks != lastChunks || sections != lastSections) {
            stableTicks = 0;
        } else {
            stableTicks++;
        }
        lastChunks = chunks;
        lastSections = sections;
        return stableTicks >= TERRAIN_STABLE_TICKS && mc.levelRenderer.hasRenderedAllSections();
    }

    private String terrainStats() {
        return "chunks " + mc.level.getChunkSource().getLoadedChunksCount()
                + ", meshed visible sections " + mc.levelRenderer.countRenderedSections()
                + ", mesher " + (mc.levelRenderer.hasRenderedAllSections() ? "idle" : "busy");
    }

    /**
     * The test client never takes the mouse: the game grabs it only while it believes its window has the focus
     * (entering a world, a change of dimension), and every grab and every release throws the cursor to the
     * window's middle, into the hand of whoever is working at the same machine. The script moves the player itself.
     */
    private void keepOffTheMouse() {
        mc.setWindowActive(false);
    }

    /** Without a grabbed mouse, someone touching the mouse cannot turn the camera mid-benchmark. */
    private void releaseMouse() {
        if (mc.mouseHandler.isMouseGrabbed()) {
            mc.mouseHandler.releaseMouse();
        }
    }

    private boolean lostWorld() {
        if (mc.level != null && mc.player != null) {
            return false;
        }
        report.error("left the world unexpectedly" + (mc.screen != null ? ", screen " + describe(mc.screen) : ""));
        finish("aborted: left the world");
        return true;
    }

    // ---- shutdown ----------------------------------------------------------------------------------------------

    /**
     * Puts back the config values, writes the summary and queues leaving the world (saved, as "Save and Quit to Title"
     * does) and stopping the game.
     */
    private void finish(String status) {
        State from = claimFinish();
        if (from == null) {
            return;
        }
        endHold("run finished");
        tremor.client.render.DeformationRenderer.watchPops(null);
        configOverrides.restore(report);
        writeSummary(status, from, true);
        mc.tell(this::shutdown);
    }

    /** Atomically ends the run; returns the state it ended in, or {@code null} if it had already finished. */
    private State claimFinish() {
        synchronized (stateLock) {
            State from = state;
            if (from == State.FINISHED) {
                return null;
            }
            state = State.FINISHED;
            finishRequestedAtMillis = System.currentTimeMillis();
            return from;
        }
    }

    /** Client thread: moves on to {@code to} unless another thread finished the run in the meantime. */
    private boolean advance(State from, State to) {
        synchronized (stateLock) {
            if (state != from) {
                return false;
            }
            state = to;
            return true;
        }
    }

    /** @param onClientThread {@code false} from the watchdog or the shutdown hook, which must not touch the game */
    private void writeSummary(String status, State from, boolean onClientThread) {
        FrameBench b = bench;
        bench = null;
        if (b != null) {
            b.forceFinish();
            writeBench(b.result(), onClientThread);
        }
        pendingShot = null;
        writeSummaryBlock(report, status, from, executed, script.steps().size(), benchCount);
    }

    private static void writeSummaryBlock(Report report, String status, State from, int executed, int steps, int benches) {
        report.line("FINISH: " + status + " (state " + from + ")");
        report.raw("");
        report.raw("summary");
        report.raw("  status      " + status);
        report.raw("  steps       " + executed + " of " + steps + " executed");
        report.raw("  benches     " + benches);
        report.raw("  errors      " + report.errorCount());
        report.raw("");
    }

    private void shutdown() {
        try {
            if (mc.level != null) {
                report.line("saving and leaving the world");
                mc.level.disconnect();
                mc.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
                report.line("world saved and closed");
            } else if (mc.getSingleplayerServer() != null) {
                mc.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
            }
        } catch (Throwable t) {
            report.error("leaving the world failed", t);
        }
        report.line("stopping the client");
        report.raw("END");
        report.close();
        mc.stop();
    }

    /**
     * Last resort for hangs where client ticks stop (e.g. a stuck integrated server): halts the JVM
     * {@link #WATCHDOG_GRACE_MS} after the global timeout, or {@link #SHUTDOWN_GRACE_MS} after finishing if the
     * process is still alive by then. Also the only part of the harness that can notice a fatal mod loading error,
     * see {@link #failModLoading()}.
     */
    private void startWatchdog() {
        long hardDeadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(config.timeoutSeconds()) + WATCHDOG_GRACE_MS;
        Thread watchdog = new Thread(() -> {
            int loadingErrorPolls = 0;
            try {
                while (true) {
                    TimeUnit.SECONDS.sleep(1);
                    long now = System.currentTimeMillis();
                    long finishedAt = finishRequestedAtMillis;
                    if (finishedAt != 0) {
                        long grace = stopGraceMs;
                        if (now - finishedAt > grace) {
                            report.error("watchdog: the client did not exit within " + grace / 1000
                                    + " s after finishing, halting the JVM");
                            // Halting skips the shutdown hook; finishing has normally put the config values back.
                            configOverrides.restoreBounded(report);
                            report.close();
                            Runtime.getRuntime().halt(stopExitCode);
                        }
                    } else if (state == State.BOOT && tick == 0 && fatalLoadingError(mc)) {
                        // No client tick has ever been seen: the game bus is not running, so nothing else will act.
                        if (++loadingErrorPolls >= LOADING_ERROR_POLLS) {
                            failModLoading();
                        }
                    } else if (now > hardDeadline) {
                        report.error("watchdog: no clean finish within timeout + " + WATCHDOG_GRACE_MS / 1000
                                + " s (state " + state + "), halting the JVM");
                        Thread client = clientThread;
                        if (client != null) {
                            report.raw("client thread stack:");
                            for (StackTraceElement e : client.getStackTrace()) {
                                report.raw("    at " + e);
                            }
                        }
                        // Halting skips the shutdown hook.
                        configOverrides.restoreBounded(report);
                        report.raw("END");
                        report.close();
                        Runtime.getRuntime().halt(EXIT_TIMEOUT);
                    } else {
                        loadingErrorPolls = 0;
                    }
                }
            } catch (InterruptedException ignored) {
            }
        }, "Tremor autotest watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    /**
     * {@code true} while the game shows the {@link LoadingErrorScreen} of a failed mod loading. After such an error
     * {@code ClientModLoader.completeModLoading} returns that screen without ever starting NeoForge's game bus, so
     * events posted there (ticks, frames, screens, {@link GameShuttingDownEvent}) never reach any listener.
     */
    private static boolean fatalLoadingError(Minecraft mc) {
        try {
            // The screen first: once it is up, loading has ended and FML's issue list is complete.
            return mc.screen instanceof LoadingErrorScreen && ModLoader.hasErrors();
        } catch (Throwable t) {
            // The issue list is filled by loader threads without synchronisation.
            return false;
        }
    }

    /**
     * Watchdog thread: mod loading failed and the game bus never started. Completes the report and queues stopping the
     * game on the client task queue, which is still processed; if that does not work either, the watchdog halts the
     * JVM {@link #MOD_LOADING_STOP_GRACE_MS} later with {@value #EXIT_MOD_LOADING_FAILED}.
     */
    private void failModLoading() {
        State from = claimFinish();
        if (from == null) {
            return;
        }
        stopGraceMs = MOD_LOADING_STOP_GRACE_MS;
        stopExitCode = EXIT_MOD_LOADING_FAILED;
        try {
            Screen screen = mc.screen;
            report.error("mod loading failed" + (screen != null ? ": " + describe(screen) : "")
                    + "; NeoForge's game event bus was not started, the harness cannot run");
            writeLoadingIssues();
            report.line("crash report: " + findCrashReport());
            writeSummary("aborted: mod loading failed", from, false);
        } catch (Throwable t) {
            report.error("cannot report the mod loading failure", t);
        }
        report.line("stopping the client");
        report.raw("END");
        report.close();
        try {
            mc.execute(mc::stop);
        } catch (Throwable t) {
            Tremor.LOGGER.error("[autotest] cannot queue stopping the game", t);
        }
    }

    /** Writes FML's mod loading errors and warnings (what the {@link LoadingErrorScreen} lists) to the report. */
    private void writeLoadingIssues() {
        List<ModLoadingIssue> issues;
        try {
            issues = ModLoader.getLoadingIssues();
        } catch (Throwable t) {
            report.line("cannot read the mod loading issues: " + t);
            return;
        }
        report.raw("mod loading issues: " + issues.size());
        for (ModLoadingIssue issue : issues) {
            String text;
            try {
                text = FMLTranslations.stripControlCodes(FMLTranslations.translateIssueEnglish(issue));
            } catch (Throwable t) {
                text = issue.toString();
            }
            List<String> lines = text.strip().lines().toList();
            report.raw("  " + issue.severity() + ": " + (lines.isEmpty() ? issue.translationKey() : lines.get(0)));
            lines.stream().skip(1).forEach(l -> report.raw("    " + l.strip()));
            if (issue.cause() != null) {
                report.raw("    cause: " + issue.cause());
                report.stackTrace(issue.cause());
            }
        }
    }

    /**
     * JVM shutdown hook. A crash ({@code Minecraft.crash}) exits through {@link System#exit} without
     * {@link Minecraft#stop()}, so {@link GameShuttingDownEvent} never fires and nothing else would complete the
     * report. Runs while the client thread may be stuck or blocked inside {@code System.exit}: it only reads game
     * fields, and neither the report nor putting back the config values makes it wait for long.
     */
    private void onJvmShutdown() {
        if (report.isClosed()) {
            return;
        }
        try {
            State from = claimFinish();
            String crashReport = findCrashReport();
            if (from != null) {
                report.error("JVM exiting without a clean stop (game crash?)");
                report.line("crash report: " + crashReport);
                if (from == State.BOOT && fatalLoadingError(mc)) {
                    // Closed on the mod loading error screen before the watchdog noticed it.
                    writeLoadingIssues();
                }
                configOverrides.restoreBounded(report);
                writeSummary("aborted: JVM exiting without a clean stop (game crash?)", from, false);
            } else {
                report.error("JVM exiting before the harness finished stopping the game (game crash?)");
                report.line("crash report: " + crashReport);
                configOverrides.restoreBounded(report);
            }
        } catch (Throwable t) {
            report.error("shutdown hook failed", t);
        }
        report.raw("END");
        report.close();
    }

    /** The newest file in {@code <gameDir>/crash-reports} written since the harness started, else that directory. */
    private String findCrashReport() {
        Path dir = mc.gameDirectory.toPath().resolve("crash-reports").toAbsolutePath().normalize();
        Path newest = null;
        long newestModified = report.startedAtMillis();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
            for (Path file : files) {
                try {
                    long modified = Files.getLastModifiedTime(file).toMillis();
                    if (modified >= newestModified && Files.isRegularFile(file)) {
                        newest = file;
                        newestModified = modified;
                    }
                } catch (IOException | RuntimeException e) {
                    // Vanished or unreadable: skip it.
                }
            }
        } catch (IOException | RuntimeException e) {
            // No such directory (nothing saved) or unreadable: point at the directory.
        }
        return newest != null ? newest.toString() : "none written since the harness started, see " + dir;
    }

    // ---- helpers -----------------------------------------------------------------------------------------------

    /** Presses the button from the task queue, like a real click, outside of any event handler. */
    private void pressLater(Button button) {
        mc.tell(() -> {
            try {
                button.onPress();
            } catch (Throwable t) {
                report.error("pressing '" + button.getMessage().getString() + "' failed", t);
                finish("aborted: exception");
            }
        });
    }

    private static Button findButton(Screen screen, Predicate<Button> filter) {
        for (GuiEventListener child : screen.children()) {
            if (child instanceof Button button && filter.test(button)) {
                return button;
            }
        }
        return null;
    }

    private String worldInfo() {
        String info = mc.gameMode != null ? mc.gameMode.getPlayerMode().getName() : "?";
        if (mc.getSingleplayerServer() != null) {
            info += ", seed " + mc.getSingleplayerServer().getWorldData().worldGenOptions().seed();
        }
        return info;
    }

    private static String fpsLabel(int limit) {
        return limit >= Options.UNLIMITED_FRAMERATE_CUTOFF ? "unlimited" : Integer.toString(limit);
    }

    private static String describe(Screen screen) {
        return screen.getClass().getSimpleName() + " '" + screen.getTitle().getString() + "'";
    }

    private static String position(LocalPlayer player) {
        return String.format(Locale.ROOT, "pos %.1f %.1f %.1f, yaw %.1f, pitch %.1f",
                player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
    }

    /**
     * What a crafting table makes of the player's first row of things, laid out three by three, or another block of its
     * first two or three ({@code at}, its own menu); it is put into the hand.
     */
    private static String craft(String at) {
        var server = Minecraft.getInstance().getSingleplayerServer();
        var result = server.submit(() -> {
            var player = server.getPlayerList().getPlayers().get(0);
            if (!at.isEmpty()) {
                var here = net.minecraft.world.inventory.ContainerLevelAccess.create(player.level(), player.blockPosition());
                var menu = switch (at) {
                    case "smithing" -> new net.minecraft.world.inventory.SmithingMenu(0, player.getInventory(), here);
                    case "anvil" -> new net.minecraft.world.inventory.AnvilMenu(0, player.getInventory(), here);
                    default -> new net.minecraft.world.inventory.GrindstoneMenu(0, player.getInventory(), here);
                };
                int laid = at.equals("smithing") ? 3 : 2;
                for (int i = 0; i < laid; i++) {
                    menu.getSlot(i).set(player.getInventory().getItem(9 + i).copy());
                }
                if (menu instanceof net.minecraft.world.inventory.AnvilMenu anvil) {
                    anvil.setItemName(player.getInventory().getItem(9).getHoverName().getString()); // its screen does so at once
                }
                var out = menu.getSlot(laid).getItem().copy();
                player.getInventory().setItem(player.getInventory().selected, out);
                return out;
            }
            java.util.List<net.minecraft.world.item.ItemStack> grid = new java.util.ArrayList<>();
            for (int i = 9; i < 18; i++) {
                grid.add(player.getInventory().getItem(i).copy());
            }
            var input = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, grid);
            var made = server.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, player.level())
                    .map(recipe -> recipe.value().assemble(input, player.registryAccess())).orElse(net.minecraft.world.item.ItemStack.EMPTY);
            player.getInventory().setItem(player.getInventory().selected, made);
            return made;
        }).join();
        var mc = Minecraft.getInstance();
        return ("craft " + at).strip() + ": " + result + " " + result.getComponentsPatch() + (result.isEmpty() ? "" : " tooltip: "
                + result.getTooltipLines(net.minecraft.world.item.Item.TooltipContext.of(mc.level), mc.player,
                        net.minecraft.world.item.TooltipFlag.NORMAL).stream().map(Component::getString).toList());
    }
}
