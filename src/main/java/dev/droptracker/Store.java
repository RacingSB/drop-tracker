package dev.droptracker;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Settings, totals and drop history on disk, in config/droptracker/. */
public final class Store {
    private static final Logger LOG = LoggerFactory.getLogger("droptracker");
    private static final int MAX_LOADED = 5000;

    public static final class Drop {
        public long time;
        public int tier;
        public String name = "";
        public String rarity = "";
        public String mob = "";
        public List<String> lore = List.of();
    }

    public static final class Tablet {
        public long time;
        public String name = "";
        public int tier;
        public String place = "";
        public String mob = "";
        public String relic = "";
        /** Kills since the one before; not set for the second of a pair. */
        public int kills;
        public boolean second;
    }

    /** Kills counted towards the next special monster, and how many the last one took. */
    public static final class EliteProgress {
        public int kills;
        public int last;
        /** Relic worn since the count began, and whether it was changed on the way. */
        String relic;
        boolean mixed;
    }

    static final class Data {
        EliteProgress elite = new EliteProgress();
        EliteProgress binder = new EliteProgress();
        EliteProgress tablet = new EliteProgress();
        /** Every fated tablet, oldest first. */
        List<Tablet> tablets = new ArrayList<>();
        /** Descriptions of the tablets and relics we have held. */
        TreeMap<String, List<String>> texts = new TreeMap<>();
        Bench bench = new Bench();
        Stats session = new Stats();
        TreeMap<String, Stats> days = new TreeMap<>();
    }

    private final Gson pretty = new GsonBuilder().setPrettyPrinting().create();
    private final Gson line = new Gson();
    private final Path dir;
    public Config config;
    private final Data data;
    /** Newest last. The file keeps everything; only the most recent entries are held in memory. */
    public final List<Drop> history = new ArrayList<>();
    private boolean dirty;
    private CompletableFuture<Void> lastSave = CompletableFuture.completedFuture(null);
    private LocalDate cachedDay;
    private Stats cachedToday;

    public Store(Path dir) {
        this.dir = dir;
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            LOG.error("Cannot create {}", dir, e);
        }
        config = read("settings.json", Config.class, new Config());
        config.sanitize();
        data = read("stats.json", Data.class, new Data());
        if (data.session == null) data.session = new Stats();
        if (data.elite == null) data.elite = new EliteProgress();
        if (data.binder == null) data.binder = new EliteProgress();
        if (data.tablet == null) data.tablet = new EliteProgress();
        if (data.tablets == null) data.tablets = new ArrayList<>();
        data.tablets.removeIf(t -> t == null || t.name == null || t.place == null || t.mob == null || t.relic == null);
        if (data.texts == null) data.texts = new TreeMap<>();
        data.texts.values().removeIf(t -> t == null);
        if (data.bench == null) data.bench = new Bench();
        data.bench.sanitize();
        if (data.days == null) data.days = new TreeMap<>();
        data.days.values().removeIf(s -> s == null);
        data.session.sanitize();
        data.days.values().forEach(Stats::sanitize);
        if (config.newSessionOnLaunch) data.session = new Stats();
        loadHistory();
    }

    private <T> T read(String file, Class<T> type, T fallback) {
        Path p = dir.resolve(file);
        for (Path from : List.of(p, dir.resolve(file + ".bak"))) {
            if (!Files.exists(from)) continue;
            try {
                T value = pretty.fromJson(Files.readString(from), type);
                if (value != null) return value;
            } catch (Exception e) {
                LOG.error("Could not read {}", from, e);
            }
            try { // keep the unreadable file instead of overwriting it
                Files.move(from, dir.resolve(from.getFileName() + ".broken-" + System.currentTimeMillis()));
            } catch (IOException e) {
                LOG.error("Could not set aside {}", from, e);
            }
        }
        return fallback;
    }

    /**
     * Safe against the computer losing power: the new file is on the disk before it takes the old one's place, and the
     * one before that stays as a backup.
     */
    private void write(String file, String text) {
        synchronized (dir) {
            try {
                Path target = dir.resolve(file);
                Path tmp = dir.resolve(file + ".tmp");
                try (FileChannel out = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                    ByteBuffer bytes = ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));
                    while (bytes.hasRemaining()) out.write(bytes);
                    out.force(true);
                }
                if (Files.exists(target)) Files.move(target, dir.resolve(file + ".bak"), StandardCopyOption.REPLACE_EXISTING);
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                LOG.error("Could not save {}", file, e);
            }
        }
    }
    private void loadHistory() {
        Path p = dir.resolve("history.jsonl");
        if (!Files.exists(p)) return;
        ArrayDeque<Drop> last = new ArrayDeque<>();
        try (Stream<String> lines = Files.lines(p)) {
            lines.forEach(l -> {
                try {
                    Drop d = line.fromJson(l, Drop.class);
                    if (d == null) return;
                    if (d.tier < 0 || d.tier > 5) d.tier = 0;
                    if (d.name == null) d.name = "";
                    if (d.rarity == null) d.rarity = "";
                    if (d.mob == null) d.mob = "";
                    if (d.lore == null) d.lore = List.of();
                    last.add(d);
                    if (last.size() > MAX_LOADED) last.removeFirst();
                } catch (RuntimeException e) {
                    LOG.warn("Skipping unreadable history line");
                }
            });
        } catch (Exception e) {
            LOG.error("Could not read history", e);
        }
        history.addAll(last);
    }

    public EliteProgress elite() {
        return data.elite;
    }

    public EliteProgress binder() {
        return data.binder;
    }

    public EliteProgress tablet() {
        return data.tablet;
    }

    List<Tablet> tablets() {
        return data.tablets;
    }

    void addTablet(Tablet t, List<String> description) {
        data.tablets.add(t);
        text(t.name, description);
        dirty = true;
    }

    void text(String item, List<String> description) {
        if (!description.isEmpty() && !description.equals(data.texts.put(item, description))) dirty = true;
    }

    List<String> text(String item) {
        return data.texts.getOrDefault(item, List.of());
    }

    Bench bench() {
        return data.bench;
    }

    /** Keeps only which relic is being worn. */
    void resetBench() {
        Bench fresh = new Bench();
        fresh.relic = data.bench.relic;
        fresh.roll = data.bench.roll;
        data.bench = fresh;
        dirty = true;
    }

    public Stats session() {
        return data.session;
    }

    public Stats today() {
        LocalDate now = LocalDate.now();
        if (!now.equals(cachedDay)) {
            cachedDay = now;
            cachedToday = data.days.computeIfAbsent(now.toString(), k -> new Stats());
        }
        return cachedToday;
    }

    public Stats allTime() {
        Stats sum = new Stats();
        data.days.values().forEach(sum::add);
        return sum;
    }

    public TreeMap<String, Stats> days() {
        return data.days;
    }

    public Stats scoped() {
        return switch (config.scope) {
            case SESSION -> session();
            case TODAY -> today();
            case ALL_TIME -> allTime();
        };
    }

    public void resetSession() {
        data.session = new Stats();
        dirty = true;
    }

    public void markDirty() {
        dirty = true;
    }

    public void addDrop(Drop d) {
        session().tiers[d.tier]++;
        today().tiers[d.tier]++;
        dirty = true;
        history.add(d);
        if (history.size() > MAX_LOADED) history.removeFirst();
        try {
            Files.writeString(dir.resolve("history.jsonl"), line.toJson(d) + "\n",
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            LOG.error("Could not append to history", e);
        }
    }

    public void saveStatsIfDirty() {
        if (!dirty) return;
        dirty = false;
        lastSave.join();
        write("stats.json", pretty.toJson(data));
    }

    /** While playing: waiting for the disk happens off the game's thread, so it cannot cause a stutter. */
    public void saveStatsInBackground() {
        if (!dirty || !lastSave.isDone()) return;
        dirty = false;
        String text = pretty.toJson(data);
        lastSave = CompletableFuture.runAsync(() -> write("stats.json", text));
    }

    public void saveConfig() {
        write("settings.json", pretty.toJson(config));
    }
}
