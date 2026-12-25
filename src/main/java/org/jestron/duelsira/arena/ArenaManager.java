package org.jestron.duelsira.arena;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardWriter;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.util.SideEffect;
import com.sk89q.worldedit.util.SideEffectSet;
import com.sk89q.worldedit.world.block.BaseBlock;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.scheduler.BukkitTask;
import org.jestron.duelsira.DuelSira;
import org.jestron.duelsira.arena.ArenaTemplate.IntList;
import org.jestron.duelsira.storage.Database;
import org.jestron.duelsira.storage.Database.StoredLocation;
import org.jestron.duelsira.util.Msg;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * Arena yonetimi ve yedek sistemi.
 * <p>
 * Arena olusturulurken bolge .schem olarak kaydedilir (once gecici dosyaya, sonra yerine tasinir: yarim yedek kalmaz)
 * ve bellekte {@link ArenaTemplate} olarak tutulur. Duel bitince:
 * <ol>
 *   <li>Arenanin chunk'larinin goruntusu parca parca alinir (ana thread, tick basina sure butcesiyle).</li>
 *   <li>Goruntu sablonla arka planda karsilastirilir.</li>
 *   <li>Fark yoksa hicbir sey yazilmaz; varsa <b>yalnizca degisen bloklar</b> yazilir, yine butceyle tick'lere yayilarak.</li>
 *   <li>Sandik/tabela gibi NBT degisiklikleri olaylarla takip edilir; sifirlama sirasinda sivi akarsa tekrar bakilir.</li>
 *   <li>Yazma hata verirse tekrar denenir; yine olmazsa arena kirli isaretli kalir ve sonraki acilista onarilir.</li>
 * </ol>
 * Tum durum degisiklikleri ana thread'de yapilir.
 */
public final class ArenaManager {

    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");
    /** Tek WorldEdit oturumunda yazilan blok; aralarda sure butcesine bakilir. */
    private static final int BATCH = 512;
    private static final int MAX_ROUNDS = 3;
    private static final int MAX_FAILURES = 3;

    private final DuelSira plugin;
    private final File folder;
    private final Map<String, Arena> arenas = new LinkedHashMap<>();
    /** chunk -> o chunk'a degen arenalar (O(1) konum sorgusu) */
    private final Map<Long, List<Arena>> chunkIndex = new HashMap<>();

    private final ArrayDeque<ResetJob> jobs = new ArrayDeque<>();
    private int resettingCount;
    private BukkitTask resetTask;
    private long tick;

    public ArenaManager(DuelSira plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "arenas");
        if (!folder.exists() && !folder.mkdirs()) {
            plugin.getLogger().severe("arenas klasoru olusturulamadi!");
        }
    }

    // ================================================================== Yukleme

    public void load() {
        arenas.clear();
        for (Database.ArenaRow row : plugin.getDatabase().loadArenasBlocking()) {
            Arena a = new Arena(row.name, row.world, row.minX, row.minY, row.minZ, row.maxX, row.maxY, row.maxZ, folder);
            a.setSpawn1(row.spawn1);
            a.setSpawn2(row.spawn2);
            arenas.put(row.name, a);
        }
        rebuildIndex();
        plugin.getLogger().info(arenas.size() + " arena yuklendi.");
    }

    public void startTasks() {
        resetTask = Bukkit.getScheduler().runTaskTimer(plugin, this::resetTick, 1L, 1L);
    }

    /** Sunucu tamamen acildiktan sonra: yedekleri bellege al, kirli arenalari sifirla. */
    public void postStartup() {
        for (Arena a : arenas.values()) {
            loadTemplate(a);
            // Sunucu duel ortasinda kapandiysa arena kirli kalmis olabilir
            if (a.getDirtyFile().exists() && a.getState() == Arena.State.FREE) {
                plugin.getLogger().info("Arena '" + a.getName() + "' onceki oturumdan kirli kalmis, sifirlaniyor.");
                a.forceFull = true;
                beginReset(a);
            }
        }
    }

    private Clipboard readSchem(File file) throws IOException {
        ClipboardFormat format = ClipboardFormats.findByFile(file);
        if (format == null) throw new IOException("schem formati taninmadi ya da dosya bozuk");
        try (InputStream in = new BufferedInputStream(new FileInputStream(file)); ClipboardReader reader = format.getReader(in)) {
            return reader.read();
        }
    }

    /** Sablonu diskteki yedekten arka planda hazirlar. */
    private void loadTemplate(Arena a) {
        if (a.loading || a.getTemplate() != null) return;
        if (!a.getSchemFile().exists()) {
            plugin.getLogger().warning("Arena '" + a.getName() + "' icin yedek bulunamadi: " + a.getSchemFile().getName()
                    + ". Arena kapali; silip yeniden olusturun.");
            return;
        }
        a.loading = true;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                bindLater(a, ArenaTemplate.of(a, readSchem(a.getSchemFile())));
            } catch (Exception | LinkageError e) {
                loadFailed(a, e);
            }
        });
    }

    private void bindLater(Arena a, ArenaTemplate t) {
        main(() -> {
            try {
                t.bind();
                a.setTemplate(t);
                a.loading = false;
                debug("Arena '" + a.getName() + "' yedegi hazir (" + t.paletteSize() + " farkli blok, " + a.getVolume() + " blok).");
                plugin.getQueueManager().onArenaFreed();
            } catch (RuntimeException | LinkageError e) {
                loadFailed(a, e);
            }
        });
    }

    private void loadFailed(Arena a, Throwable e) {
        plugin.getLogger().log(Level.SEVERE, "Arena '" + a.getName() + "' yedegi okunamadi, arena kapali. Silip yeniden olusturun.", e);
        main(() -> a.loading = false);
    }

    /** Arka plandan ana thread'e; plugin kapaniyorsa sessizce birakir. */
    private void main(Runnable r) {
        if (Bukkit.isPrimaryThread()) {
            r.run();
            return;
        }
        if (!plugin.isEnabled()) return;
        try {
            Bukkit.getScheduler().runTask(plugin, r);
        } catch (IllegalPluginAccessException ignored) {
            // tam bu anda kapandi
        }
    }

    // ================================================================== Yonetim

    public void createArena(Player player, String rawName) {
        String name = rawName.toLowerCase(Locale.ROOT);
        if (!NAME.matcher(name).matches()) {
            Msg.send(player, "arena-invalid-name");
            return;
        }
        if (arenas.containsKey(name)) {
            Msg.send(player, "arena-exists", "arena", name);
            return;
        }
        com.sk89q.worldedit.world.World weWorld = BukkitAdapter.adapt(player.getWorld());
        Region selection;
        try {
            LocalSession session = WorldEdit.getInstance().getSessionManager().get(BukkitAdapter.adapt(player));
            selection = session.getSelection(weWorld);
        } catch (IncompleteRegionException e) {
            Msg.send(player, "arena-no-selection");
            return;
        }
        if (selection == null) {
            Msg.send(player, "arena-no-selection");
            return;
        }
        BlockVector3 min = selection.getMinimumPoint();
        BlockVector3 max = selection.getMaximumPoint();
        CuboidRegion region = new CuboidRegion(weWorld, min, max);
        Arena arena = new Arena(name, player.getWorld().getName(), min.getBlockX(), min.getBlockY(), min.getBlockZ(),
                max.getBlockX(), max.getBlockY(), max.getBlockZ(), folder);
        if (arena.getVolume() > ArenaTemplate.MAX_VOLUME) {
            Msg.send(player, "arena-too-big", "blocks", arena.getVolume(), "max", ArenaTemplate.MAX_VOLUME);
            return;
        }
        for (Arena other : arenas.values()) {
            // Ust uste binen arenalar birbirinin yedegini bozar
            if (other.getWorldName().equals(arena.getWorldName()) && other.getBoundingBox().overlaps(arena.getBoundingBox())) {
                Msg.send(player, "arena-overlap", "arena", other.getName());
                return;
            }
        }

        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        clipboard.setOrigin(min);
        try (EditSession es = WorldEdit.getInstance().newEditSession(weWorld)) {
            ForwardExtentCopy copy = new ForwardExtentCopy(es, region, clipboard, min);
            copy.setCopyingEntities(false);
            Operations.complete(copy);
        } catch (WorldEditException e) {
            plugin.getLogger().log(Level.SEVERE, "Arena kopyalanamadi: " + name, e);
            Msg.send(player, "arena-create-error");
            return;
        }

        arena.loading = true;
        arenas.put(name, arena);
        rebuildIndex();
        plugin.getDatabase().insertArena(name, arena.getWorldName(), arena.getMinX(), arena.getMinY(), arena.getMinZ(),
                arena.getMaxX(), arena.getMaxY(), arena.getMaxZ());

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                writeSchem(arena, clipboard);
            } catch (Exception | LinkageError e) {
                plugin.getLogger().log(Level.SEVERE, "Arena yedegi diske yazilamadi: " + name, e);
                main(() -> Msg.send(player, "arena-save-error", "arena", name));
            }
            try {
                bindLater(arena, ArenaTemplate.of(arena, clipboard));
            } catch (RuntimeException | LinkageError e) {
                loadFailed(arena, e);
            }
        });
        Msg.send(player, "arena-created", "arena", name, "blocks", arena.getVolume());
    }

    /** Once gecici dosyaya yazar: sunucu yazarken cokerse eldeki yedek bozulmaz. */
    private void writeSchem(Arena a, Clipboard clipboard) throws IOException {
        ClipboardFormat format = ClipboardFormats.findByAlias("schem");
        if (format == null) format = ClipboardFormats.findByAlias("sponge");
        if (format == null) throw new IOException("WorldEdit schem formati bulunamadi");
        Path target = a.getSchemFile().toPath();
        Path temp = target.resolveSibling(a.getName() + ".schem.yeni");
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(temp)); ClipboardWriter writer = format.getWriter(out)) {
            writer.write(clipboard);
        }
        if (a.deleted) {
            Files.deleteIfExists(temp);
            return;
        }
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        if (a.deleted) Files.deleteIfExists(target);
    }

    public void deleteArena(Player player, String rawName) {
        String name = rawName.toLowerCase(Locale.ROOT);
        Arena arena = arenas.get(name);
        if (arena == null) {
            Msg.send(player, "arena-not-found", "arena", name);
            return;
        }
        if (arena.getState() != Arena.State.FREE) {
            Msg.send(player, "arena-busy", "arena", name);
            return;
        }
        arena.deleted = true;
        arenas.remove(name);
        rebuildIndex();
        plugin.getDatabase().deleteArena(name);
        if (arena.getSchemFile().exists() && !arena.getSchemFile().delete()) {
            plugin.getLogger().warning("Schem silinemedi: " + arena.getSchemFile());
        }
        if (arena.getDirtyFile().exists() && !arena.getDirtyFile().delete()) {
            plugin.getLogger().warning("Dirty dosyasi silinemedi: " + arena.getDirtyFile());
        }
        Msg.send(player, "arena-deleted", "arena", name);
    }

    public void setSpawn(Player player, String rawName, int which) {
        Arena arena = getArena(rawName);
        if (arena == null) {
            Msg.send(player, "arena-not-found", "arena", rawName);
            return;
        }
        Location loc = player.getLocation();
        if (!arena.isInside(loc)) {
            Msg.send(player, "arena-spawn-outside");
            return;
        }
        StoredLocation sl = StoredLocation.of(loc);
        if (which == 1) arena.setSpawn1(sl);
        else arena.setSpawn2(sl);
        plugin.getDatabase().updateSpawn(arena.getName(), which, sl);
        Msg.send(player, "arena-spawn-set", "arena", arena.getName(), "spawn", which);
    }

    /** /duel arena <isim> sifirla : bos arenayi zorla tam sifirlar. */
    public void forceReset(Player player, String rawName) {
        Arena arena = getArena(rawName);
        if (arena == null) {
            Msg.send(player, "arena-not-found", "arena", rawName);
            return;
        }
        if (arena.getState() != Arena.State.FREE) {
            Msg.send(player, "arena-busy", "arena", arena.getName());
            return;
        }
        arena.forceFull = true;
        beginReset(arena);
        Msg.send(player, "arena-reset-queued", "arena", arena.getName());
    }

    // ================================================================== Sorgular

    public Arena getArena(String name) {
        return name == null ? null : arenas.get(name.toLowerCase(Locale.ROOT));
    }

    public Collection<Arena> getArenas() {
        return Collections.unmodifiableCollection(arenas.values());
    }

    public List<String> getArenaNames() {
        return new ArrayList<>(arenas.keySet());
    }

    public boolean hasReadyArena() {
        for (Arena a : arenas.values()) if (a.isReady()) return true;
        return false;
    }

    public boolean hasFreeArena() {
        for (Arena a : arenas.values()) if (a.isFree() && a.isReady()) return true;
        return false;
    }

    /** Rastgele bos ve hazir arena, yoksa null. */
    public Arena findRandomFree() {
        List<Arena> free = new ArrayList<>();
        for (Arena a : arenas.values()) {
            if (a.isFree() && a.isReady()) free.add(a);
        }
        if (free.isEmpty()) return null;
        return free.get(ThreadLocalRandom.current().nextInt(free.size()));
    }

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    private void rebuildIndex() {
        chunkIndex.clear();
        for (Arena a : arenas.values()) {
            for (int cx = a.getMinX() >> 4; cx <= a.getMaxX() >> 4; cx++) {
                for (int cz = a.getMinZ() >> 4; cz <= a.getMaxZ() >> 4; cz++) {
                    chunkIndex.computeIfAbsent(chunkKey(cx, cz), k -> new ArrayList<>(1)).add(a);
                }
            }
        }
    }

    /** O(1): blok koordinatindaki arena. */
    public Arena arenaAt(World w, int x, int y, int z) {
        if (w == null || chunkIndex.isEmpty()) return null;
        List<Arena> list = chunkIndex.get(chunkKey(x >> 4, z >> 4));
        if (list == null) return null;
        String wn = w.getName();
        for (Arena a : list) {
            if (a.getWorldName().equals(wn) && a.contains(x, y, z)) return a;
        }
        return null;
    }

    public Arena arenaAt(Block b) {
        return b == null ? null : arenaAt(b.getWorld(), b.getX(), b.getY(), b.getZ());
    }

    public Arena getArenaAt(Location loc) {
        if (loc == null) return null;
        return arenaAt(loc.getWorld(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
    }

    // ================================================================== Durum

    private void changeState(Arena a, Arena.State s) {
        if (a.getState() == s) return;
        if (a.getState() == Arena.State.RESETTING) resettingCount--;
        if (s == Arena.State.RESETTING) resettingCount++;
        a.setState(s);
    }

    /** Herhangi bir arena sifirlaniyor mu (dinleyicilerin hizli filtresi). */
    public boolean hasResetting() {
        return resettingCount > 0;
    }

    public void reserve(Arena a) {
        changeState(a, Arena.State.RESERVED);
    }

    /** Rezervasyonu iptal eder (duel baslamadan). Arena bozulmadigi icin sifirlama gerekmez. */
    public void unreserve(Arena a) {
        if (a.getState() == Arena.State.RESERVED) {
            changeState(a, Arena.State.FREE);
            plugin.getQueueManager().onArenaFreed();
        }
    }

    public void occupy(Arena a) {
        changeState(a, Arena.State.IN_USE);
        if (a.getDirtyFile().exists()) return;
        try {
            if (!a.getDirtyFile().createNewFile()) {
                plugin.getLogger().fine("dirty dosyasi olusturulamadi: " + a.getName());
            }
        } catch (IOException e) {
            plugin.getLogger().warning("dirty dosyasi olusturulamadi: " + a.getName());
        }
    }

    /** Duel bitti: arena akilli sifirlama kuyruguna girer, bitince bosa cikar. */
    public void release(Arena a) {
        if (arenas.get(a.getName()) != a) return; // silinmis
        beginReset(a);
    }

    private void beginReset(Arena a) {
        if (a.getState() == Arena.State.RESETTING) return;
        changeState(a, Arena.State.RESETTING);
        jobs.addLast(new ResetJob(a));
    }

    // ------------------------------------------------------------------ olay takibi (ArenaListener)

    /** Sandik/tabela vb. NBT degisikligi olabilecek blok. */
    public void markNbtChange(Block b) {
        Arena a = arenaAt(b);
        if (a != null) a.markNbtDirty(b.getX(), b.getY(), b.getZ());
    }

    public void markNbtChange(Location l) {
        if (l == null || l.getWorld() == null) return;
        Arena a = arenaAt(l.getWorld(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
        if (a != null) a.markNbtDirty(l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    /** Sifirlanan arenada blok degisti (akan sivi, dusen blok, patlama...). */
    public void markChangeDuringReset(Block b) {
        if (resettingCount == 0 || b == null) return;
        Arena a = arenaAt(b);
        if (a != null && a.getState() == Arena.State.RESETTING) a.changedDuringReset = true;
    }

    // ------------------------------------------------------------------ sifirlama

    /** Tick basina sure butcesi: ayni anda kac duel biterse bitsin sunucu takilmaz. */
    private void resetTick() {
        if (jobs.isEmpty()) return;
        tick++;
        double ms = Math.max(0.5, plugin.getConfig().getDouble("arena-reset.max-ms-per-tick", 3));
        long end = System.nanoTime() + (long) (ms * 1_000_000L);
        int waiting = 0;
        do {
            ResetJob job = jobs.pollFirst();
            boolean worked;
            try {
                worked = job.step();
            } catch (RuntimeException | LinkageError e) {
                job.failed(e);
                worked = true;
            }
            if (!job.done) jobs.addLast(job);
            waiting = worked ? 0 : waiting + 1;
        } while (waiting < jobs.size() && System.nanoTime() < end);
    }

    private enum Stage { START, SNAPSHOT, COMPARE, WRITE }

    /** Tek arenanin sifirlanmasi; {@link #step} her cagrida kucuk bir is yapar. */
    private final class ResetJob {
        final Arena arena;
        final Map<Long, ChunkSnapshot> snapshots = new LinkedHashMap<>();
        final List<Chunk> tickets = new ArrayList<>();
        Stage stage = Stage.START;
        boolean done;
        boolean full;
        World world;
        ArenaTemplate template;
        int cx, cz;
        int round;
        int failures;
        long resumeAt;
        int written;
        int cursor;
        long mainNs;
        volatile IntList changes;
        volatile Throwable error;

        ResetJob(Arena arena) {
            this.arena = arena;
        }

        /** @return is yapildi mi; beklemedeyse false */
        boolean step() {
            if (arenas.get(arena.getName()) != arena || arena.getState() != Arena.State.RESETTING) {
                end();
                return true;
            }
            if (tick < resumeAt) return false;
            long t = System.nanoTime();
            boolean worked = switch (stage) {
                case START -> start();
                case SNAPSHOT -> snapshot();
                case COMPARE -> compared();
                case WRITE -> write();
            };
            if (worked) mainNs += System.nanoTime() - t;
            return worked;
        }

        private boolean start() {
            world = arena.getWorld();
            template = arena.getTemplate();
            if (template == null && arena.loading) return false;
            if (world == null || template == null) {
                plugin.getLogger().warning("Arena '" + arena.getName() + "' sifirlanamadi: "
                        + (world == null ? "dunyasi yuklu degil." : "yedegi yok."));
                free();
                return true;
            }
            int every = plugin.getConfig().getInt("arena-reset.full-reset-every", 50);
            full = arena.forceFull || every > 0 && arena.resetsSinceFull >= every;
            arena.changedDuringReset = false;
            snapshots.clear();
            changes = null;
            error = null;
            cursor = 0;
            hold();
            removeEntities(arena, world);
            cx = arena.getMinX() >> 4;
            cz = arena.getMinZ() >> 4;
            stage = Stage.SNAPSHOT;
            return true;
        }

        /** Yuklu chunk'lar is bitene kadar yuklu kalsin: bosaltilip geri yuklenmesi pahali. */
        private void hold() {
            if (!tickets.isEmpty()) return;
            for (int x = arena.getMinX() >> 4; x <= arena.getMaxX() >> 4; x++) {
                for (int z = arena.getMinZ() >> 4; z <= arena.getMaxZ() >> 4; z++) {
                    if (world.isChunkLoaded(x, z) && world.addPluginChunkTicket(x, z, plugin)) {
                        tickets.add(world.getChunkAt(x, z));
                    }
                }
            }
        }

        private boolean snapshot() {
            snapshots.put(chunkKey(cx, cz), world.getChunkAt(cx, cz).getChunkSnapshot(false, false, false));
            if (++cz > arena.getMaxZ() >> 4) {
                cz = arena.getMinZ() >> 4;
                cx++;
            }
            if (cx > arena.getMaxX() >> 4) {
                stage = Stage.COMPARE;
                Bukkit.getScheduler().runTaskAsynchronously(plugin, this::compare);
            }
            return true;
        }

        /** Arka planda. */
        private void compare() {
            try {
                IntList out = new IntList();
                for (Map.Entry<Long, ChunkSnapshot> e : snapshots.entrySet()) {
                    template.diff(arena, e.getValue(), (int) (e.getKey() >> 32), (int) (long) e.getKey(), out);
                }
                changes = out;
            } catch (Throwable t) {
                error = t;
            }
        }

        private boolean compared() {
            if (error != null) {
                failed(error);
                return true;
            }
            IntList found = changes;
            if (found == null) return false;
            snapshots.clear();
            addNbt(found);
            stage = Stage.WRITE;
            return true;
        }

        private void addNbt(IntList to) {
            Set<Integer> dirty = arena.drainNbtDirty();
            if (full) {
                for (int i : template.nbtIndices()) to.add(i);
            } else {
                for (int i : dirty) to.add(i);
            }
        }

        private boolean write() {
            int to = Math.min(changes.size(), cursor + BATCH);
            if (cursor < to) {
                try (EditSession es = newSession(world)) {
                    for (int n = cursor; n < to; n++) put(es, changes.get(n));
                } catch (WorldEditException e) {
                    failed(e);
                    return true;
                }
                written += to - cursor;
                cursor = to;
                if (cursor < changes.size()) return true;
            }
            // Bu sirada sivi akti / blok dustu: bir tur daha
            if (arena.changedDuringReset && ++round < MAX_ROUNDS) {
                stage = Stage.START;
                resumeAt = tick + 5;
                return true;
            }
            debug("Arena '" + arena.getName() + "': " + (written == 0 ? "degisiklik yok, hicbir blok yazilmadi" : written + " blok geri yuklendi")
                    + (full ? " (tam kontrol)" : "") + ", ana thread " + String.format(Locale.ROOT, "%.2f", mainNs / 1e6) + " ms");
            if (full) {
                arena.forceFull = false;
                arena.resetsSinceFull = 0;
            } else {
                arena.resetsSinceFull++;
            }
            clean(arena);
            free();
            return true;
        }

        private void put(EditSession es, int i) throws WorldEditException {
            BlockVector3 at = BlockVector3.at(arena.getMinX() + i % arena.getSizeX(),
                    arena.getMinY() + i / (arena.getSizeX() * arena.getSizeZ()),
                    arena.getMinZ() + i / arena.getSizeX() % arena.getSizeZ());
            BaseBlock whole = template.full(i);
            if (whole != null) es.setBlock(at, whole);
            else es.setBlock(at, template.state(i));
        }

        /** Tekrar dener; olmazsa arena kirli isaretli kalir (acilista ve sonraki duelde onarilir). */
        void failed(Throwable e) {
            arena.forceFull = true;
            if (++failures < MAX_FAILURES) {
                plugin.getLogger().log(Level.WARNING, "Arena '" + arena.getName() + "' sifirlanirken hata, tekrar denenecek.", e);
                stage = Stage.START;
                resumeAt = tick + 40;
                return;
            }
            plugin.getLogger().log(Level.SEVERE, "Arena '" + arena.getName() + "' sifirlanamadi! /duel arena " + arena.getName() + " sifirla", e);
            free();
        }

        private void free() {
            end();
            changeState(arena, Arena.State.FREE);
            plugin.getQueueManager().onArenaFreed();
        }

        void end() {
            done = true;
            snapshots.clear();
            for (Chunk c : tickets) c.getWorld().removePluginChunkTicket(c.getX(), c.getZ(), plugin);
            tickets.clear();
        }

        /** Hepsini tek seferde yapar (sunucu kapanirken). */
        void now() throws WorldEditException {
            world = arena.getWorld();
            template = arena.getTemplate();
            if (world == null || template == null) return; // kirli isareti kalir, acilista onarilir
            removeEntities(arena, world);
            IntList out = new IntList();
            for (int x = arena.getMinX() >> 4; x <= arena.getMaxX() >> 4; x++) {
                for (int z = arena.getMinZ() >> 4; z <= arena.getMaxZ() >> 4; z++) {
                    template.diff(arena, world.getChunkAt(x, z).getChunkSnapshot(false, false, false), x, z, out);
                }
            }
            full = true;
            addNbt(out);
            try (EditSession es = newSession(world)) {
                for (int n = 0; n < out.size(); n++) put(es, out.get(n));
            }
            clean(arena);
        }
    }

    private void clean(Arena a) {
        if (a.getDirtyFile().exists() && !a.getDirtyFile().delete()) {
            plugin.getLogger().fine("dirty dosyasi silinemedi: " + a.getName());
        }
    }

    /** Yere dusen esyalar, oklar, tekneler, mobs vs. Arenanin susleri (cerceve, zirh standi, hologram, NPC) kalir. */
    private void removeEntities(Arena a, World world) {
        for (Entity e : world.getNearbyEntities(a.getBoundingBox())) {
            if (e instanceof Player || e instanceof Hanging || e instanceof ArmorStand || e instanceof Display || e instanceof Interaction) continue;
            if (e.hasMetadata("NPC") || plugin.getNpcManager().isNpc(e)) continue;
            e.remove();
        }
    }

    private EditSession newSession(World world) {
        EditSession es = WorldEdit.getInstance().newEditSession(BukkitAdapter.adapt(world));
        try {
            es.setSideEffectApplier(SideEffectSet.defaults().with(SideEffect.NEIGHBORS, SideEffect.State.OFF));
        } catch (RuntimeException | LinkageError ignored) {
            // FAWE vb. desteklemiyorsa varsayilanla devam
        }
        return es;
    }

    /** Plugin kapanirken: kullanimdaki / sirada bekleyen arenalari aninda sifirla. */
    public void resetAllInUse() {
        if (resetTask != null) resetTask.cancel();
        for (ResetJob job : jobs) job.end();
        jobs.clear();
        for (Arena a : arenas.values()) {
            if (a.isActive()) {
                try {
                    new ResetJob(a).now();
                } catch (Exception | LinkageError e) {
                    plugin.getLogger().log(Level.SEVERE, "Arena '" + a.getName() + "' kapanista sifirlanamadi, acilista denenecek.", e);
                }
            }
            changeState(a, Arena.State.FREE);
        }
    }

    private void debug(String s) {
        if (plugin.getConfig().getBoolean("settings.debug", false)) plugin.getLogger().info(s);
    }
}
