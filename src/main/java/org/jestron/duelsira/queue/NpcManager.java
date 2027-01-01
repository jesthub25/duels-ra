package org.jestron.duelsira.queue;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;
import org.jestron.duelsira.DuelSira;
import org.jestron.duelsira.util.Msg;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Duel sirasi NPC'leri: AI'si kapali, hareketsiz, olumsuz moblar.
 * Konumlari npcs.yml'de tutulur; silinir/oldurulurse otomatik yeniden olusturulur.
 * Kapladigi yere gorunmez bariyer konur: blok gibi katidir, icine girilemez. Bariyere tiklamak NPC'ye tiklamaktir.
 */
public final class NpcManager {

    public static final class NpcData {
        final String id;
        final EntityType type;
        final String world;
        final double x, y, z;
        final float yaw;
        UUID entity;
        /** Bizim koydugumuz bariyerler -> orada daha once duran blok. */
        final Map<Cell, String> placed = new LinkedHashMap<>();

        NpcData(String id, EntityType type, String world, double x, double y, double z, float yaw, UUID entity) {
            this.id = id;
            this.type = type;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.entity = entity;
        }

        Location location() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, 0f);
        }

        public String getId() { return id; }
        public EntityType getType() { return type; }
        public String getWorld() { return world; }
        public double getX() { return x; }
        public double getY() { return y; }
        public double getZ() { return z; }
    }

    private record Cell(String world, int x, int y, int z) {
        static Cell of(Block b) {
            return new Cell(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
        }
    }

    private static final List<String> MOB_NAMES;

    static {
        List<String> names = new ArrayList<>();
        for (EntityType t : EntityType.values()) {
            if (isAllowedType(t)) names.add(t.getKey().getKey());
        }
        Collections.sort(names);
        MOB_NAMES = Collections.unmodifiableList(names);
    }

    private final DuelSira plugin;
    private final NamespacedKey key;
    private final File file;
    private final Map<String, NpcData> npcs = new LinkedHashMap<>();
    /** NPC'lerin kapladigi bariyerler -> NPC. */
    private final Map<Cell, String> solid = new HashMap<>();
    private boolean unreadable;
    private BukkitTask validateTask;

    public NpcManager(DuelSira plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "queue_npc");
        this.file = new File(plugin.getDataFolder(), "npcs.yml");
    }

    @SuppressWarnings("deprecation")
    private static boolean isAllowedType(EntityType t) {
        if (t == null || t == EntityType.UNKNOWN || !t.isSpawnable() || !t.isAlive()) return false;
        Class<? extends Entity> c = t.getEntityClass();
        return c != null && Mob.class.isAssignableFrom(c);
    }

    public static List<String> getMobNames() {
        return MOB_NAMES;
    }

    public static EntityType parseType(String s) {
        if (s == null) return null;
        String in = s.toLowerCase(Locale.ROOT);
        if (in.startsWith("minecraft:")) in = in.substring(10);
        for (EntityType t : EntityType.values()) {
            if (!isAllowedType(t)) continue;
            if (t.getKey().getKey().equals(in) || t.name().equalsIgnoreCase(in)) return t;
        }
        return null;
    }

    // ================================================================== Kalicilik

    public void load() {
        npcs.clear();
        solid.clear();
        if (!file.exists()) return;
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            unreadable = true; // kopyasi saklanir, dunyadaki NPC'lere dokunulmaz
            plugin.getLogger().log(Level.SEVERE, "npcs.yml okunamadi, kopyasi saklandi: npcs.yml.bozuk", e);
            try {
                Files.copy(file.toPath(), new File(file.getPath() + ".bozuk").toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException x) {
                plugin.getLogger().log(Level.SEVERE, "npcs.yml kopyalanamadi", x);
            }
            return;
        }
        ConfigurationSection sec = y.getConfigurationSection("npcs");
        if (sec == null) return;
        for (String id : sec.getKeys(false)) {
            ConfigurationSection n = sec.getConfigurationSection(id);
            if (n == null) continue;
            EntityType type = parseType(n.getString("type"));
            if (type == null) {
                plugin.getLogger().warning("NPC '" + id + "' gecersiz tur: " + n.getString("type"));
                continue;
            }
            UUID ent = null;
            try {
                String es = n.getString("entity");
                if (es != null) ent = UUID.fromString(es);
            } catch (IllegalArgumentException ignored) {
            }
            NpcData d = new NpcData(id, type, n.getString("world", "world"), n.getDouble("x"), n.getDouble("y"),
                    n.getDouble("z"), (float) n.getDouble("yaw"), ent);
            for (String line : n.getStringList("bariyer")) { // x,y,z;eski blok
                String[] parts = line.split(";", 2);
                String[] at = parts[0].split(",");
                try {
                    Cell c = new Cell(d.world, Integer.parseInt(at[0]), Integer.parseInt(at[1]), Integer.parseInt(at[2]));
                    d.placed.put(c, parts.length > 1 ? parts[1] : "minecraft:air");
                    solid.put(c, id);
                } catch (RuntimeException ex) {
                    plugin.getLogger().warning("NPC '" + id + "' bariyer satiri gecersiz: " + line);
                }
            }
            npcs.put(id, d);
        }
        plugin.getLogger().info(npcs.size() + " duel sirasi NPC'si yuklendi.");
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (NpcData d : npcs.values()) {
            String p = "npcs." + d.id + ".";
            y.set(p + "type", d.type.getKey().getKey());
            y.set(p + "world", d.world);
            y.set(p + "x", d.x);
            y.set(p + "y", d.y);
            y.set(p + "z", d.z);
            y.set(p + "yaw", (double) d.yaw);
            y.set(p + "entity", d.entity == null ? null : d.entity.toString());
            List<String> cells = new ArrayList<>();
            d.placed.forEach((c, old) -> cells.add(c.x + "," + c.y + "," + c.z + ";" + old));
            y.set(p + "bariyer", cells.isEmpty() ? null : cells);
        }
        try {
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "npcs.yml kaydedilemedi", e);
        }
    }

    public void startTasks() {
        validateTask = Bukkit.getScheduler().runTaskTimer(plugin, this::validateAll, 40L, 100L);
    }

    public void shutdown() {
        if (validateTask != null) validateTask.cancel();
        save();
    }

    // ================================================================== Islemler

    public boolean isNpc(Entity e) {
        return e != null && e.getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    private String npcId(Entity e) {
        return e.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    public void create(Player p, EntityType type) {
        Location pl = p.getLocation();
        float yaw = Location.normalizeYaw(pl.getYaw());
        Location loc = new Location(pl.getWorld(), pl.getBlockX() + 0.5, pl.getY(), pl.getBlockZ() + 0.5, yaw, 0f);
        int n = 1;
        while (npcs.containsKey("npc" + n)) n++;
        String id = "npc" + n;
        NpcData d = new NpcData(id, type, loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), null);
        Entity e = spawn(d, loc);
        if (e == null) {
            Msg.send(p, "npc-spawn-failed");
            return;
        }
        npcs.put(id, d);
        fill(d, e);
        save();
        Msg.send(p, "npc-created", "id", id, "type", type.getKey().getKey());
    }

    private Entity spawn(NpcData d, Location loc) {
        Class<? extends Entity> cls = d.type.getEntityClass();
        if (cls == null || loc.getWorld() == null) return null;
        try {
            Entity e = loc.getWorld().spawn(loc, cls, ent -> configure(ent, d.id, loc));
            d.entity = e.getUniqueId();
            // Orumcek binicisi, tavuk binen zombi gibi rastgele esler kalmasin
            Entity mount = e.getVehicle();
            if (mount != null) {
                e.leaveVehicle();
                mount.remove();
            }
            for (Entity rider : e.getPassengers()) rider.remove();
            return e;
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "NPC olusturulamadi: " + d.id, ex);
            return null;
        }
    }

    private void configure(Entity ent, String id, Location loc) {
        ent.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        ent.setPersistent(true);
        ent.setSilent(true);
        ent.setInvulnerable(true);
        ent.setGravity(false);
        ent.setFireTicks(0);
        ent.setCustomName(Msg.color(plugin.getConfig().getString("npc.name", "&6&lDUEL SIRASI")));
        ent.setCustomNameVisible(true);
        ent.setRotation(loc.getYaw(), 0f);
        if (ent instanceof LivingEntity le) {
            le.setAI(false);
            le.setRemoveWhenFarAway(false);
            le.setCollidable(false);
            le.setCanPickupItems(false);
        }
        if (ent instanceof Ageable age) age.setAdult(); // rastgele yavru cikmasin
    }

    /** Oyuncuya en yakin NPC'yi (5 blok) kaldirir. */
    public void removeNearest(Player p) {
        Entity best = null;
        double bestDist = 25.0;
        for (Entity e : p.getNearbyEntities(5, 5, 5)) {
            if (!isNpc(e)) continue;
            double d = e.getLocation().distanceSquared(p.getLocation());
            if (d < bestDist) {
                bestDist = d;
                best = e;
            }
        }
        if (best == null) {
            Msg.send(p, "npc-none-near");
            return;
        }
        String id = npcId(best);
        best.remove();
        if (id != null) remove(id);
        Msg.send(p, "npc-removed", "id", id == null ? "?" : id);
    }

    public boolean remove(String id) {
        NpcData d = npcs.remove(id);
        if (d == null) return false;
        if (d.entity != null) {
            Entity e = Bukkit.getEntity(d.entity);
            if (e != null) e.remove(); // yuklu degilse chunk yuklenince silinir (removeOrphans)
        }
        clear(d);
        save();
        return true;
    }

    // ================================================================== Bariyer

    public boolean isSolid(Block b) {
        return b != null && b.getType() == Material.BARRIER && solid.containsKey(Cell.of(b));
    }

    /** Mobun kapladigi hucreler: en az iki blok yuksek (ustune cikilmasin), genis moblarda en az yarisi dolu olanlar. */
    private static List<Cell> cells(NpcData d, Entity e) {
        double half = Math.min(e.getWidth(), 5) / 2;
        double height = Math.min(Math.max(e.getHeight(), 1.8), 4);
        List<Cell> out = new ArrayList<>(2);
        for (int x = floor(d.x - half); x <= floor(d.x + half); x++) {
            if (!covers(d.x, half, x)) continue;
            for (int z = floor(d.z - half); z <= floor(d.z + half); z++) {
                if (!covers(d.z, half, z)) continue;
                for (int y = floor(d.y); y <= floor(d.y + height - 0.05); y++) out.add(new Cell(d.world, x, y, z));
            }
        }
        return out;
    }

    private static boolean covers(double center, double half, int cell) {
        return cell == floor(center) || Math.min(center + half, cell + 1) - Math.max(center - half, cell) >= 0.5;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    /** Bos yerlere bariyer koyar, icinde kalan oyuncuyu disari alir. Hali, basamak gibi bloklara dokunmaz. */
    private boolean fill(NpcData d, Entity e) {
        World w = e.getWorld();
        if (!plugin.getConfig().getBoolean("npc.solid", true)) {
            if (d.placed.isEmpty()) return false;
            clear(d);
            return true;
        }
        boolean put = false;
        int reach = 0;
        for (Cell c : cells(d, e)) {
            reach = Math.max(reach, Math.max(Math.abs(c.x - floor(d.x)), Math.abs(c.z - floor(d.z))));
            if (c.y < w.getMinHeight() || c.y >= w.getMaxHeight() || !w.isChunkLoaded(c.x >> 4, c.z >> 4)) continue;
            Block b = w.getBlockAt(c.x, c.y, c.z);
            if (b.getType() != Material.BARRIER) {
                if (!b.isPassable() || b.isLiquid()) continue;
                d.placed.putIfAbsent(c, b.getBlockData().getAsString());
                b.setType(Material.BARRIER, false);
                put = true;
            }
            solid.put(c, d.id);
        }
        if (put) pushOut(d, w, reach + 1);
        return put;
    }

    /** NPC'nin yerindeki oyuncu, NPC'ye bakacak sekilde yanindaki bos yere alinir: once onu, sonra arkasi ve yanlari. */
    private void pushOut(NpcData d, World w, int distance) {
        BoundingBox body = null;
        for (Map.Entry<Cell, String> en : solid.entrySet()) {
            if (!en.getValue().equals(d.id)) continue;
            Cell c = en.getKey();
            BoundingBox one = new BoundingBox(c.x, c.y, c.z, c.x + 1, c.y + 1, c.z + 1);
            if (body == null) body = one;
            else body.union(one);
        }
        if (body == null) return;
        for (Player p : w.getPlayers()) {
            if (p.getGameMode() == GameMode.SPECTATOR || !p.getBoundingBox().overlaps(body)) continue;
            int quarter = Math.floorMod(Math.round(d.yaw / 90f), 4); // 0 guney, 1 bati, 2 kuzey, 3 dogu
            for (int turn : new int[]{0, 2, 1, 3}) {
                int q = (quarter + turn) % 4;
                int dx = q == 1 ? -1 : q == 3 ? 1 : 0;
                int dz = q == 0 ? 1 : q == 2 ? -1 : 0;
                Location to = new Location(w, floor(d.x) + 0.5 + dx * distance, d.y, floor(d.z) + 0.5 + dz * distance);
                Block feet = to.getBlock();
                if (!feet.isPassable() || !feet.getRelative(0, 1, 0).isPassable() || feet.getRelative(0, -1, 0).isPassable()) continue;
                to.setYaw(Location.normalizeYaw(q * 90f + 180f));
                p.teleport(to);
                break;
            }
        }
    }

    private void clear(NpcData d) {
        solid.values().removeIf(d.id::equals);
        World w = Bukkit.getWorld(d.world);
        if (w == null) return;
        for (Map.Entry<Cell, String> en : d.placed.entrySet()) {
            Cell c = en.getKey();
            Block b = w.getBlockAt(c.x, c.y, c.z);
            if (b.getType() != Material.BARRIER) continue;
            try {
                b.setBlockData(Bukkit.createBlockData(en.getValue()), false);
            } catch (IllegalArgumentException ex) {
                b.setType(Material.AIR, false);
            }
        }
        d.placed.clear();
    }

    /** Uzaktan (chunk yuklu degilken) kaldirilan NPC'nin dunyada kalan mobu. */
    public void removeOrphans(List<Entity> loaded) {
        if (unreadable) return;
        for (Entity e : loaded) {
            if (isNpc(e) && !npcs.containsKey(npcId(e))) e.remove();
        }
    }

    public List<NpcData> list() {
        return new ArrayList<>(npcs.values());
    }

    // ================================================================== Dogrulama

    /** Yuklu chunk'lardaki NPC'leri kontrol eder: yoksa olusturur, kaydiysa yerine koyar. */
    public void validateAll() {
        boolean changed = false;
        for (NpcData d : npcs.values()) {
            changed |= validate(d);
        }
        if (changed) save();
    }

    public boolean hasNpcIn(Chunk chunk) {
        String wn = chunk.getWorld().getName();
        for (NpcData d : npcs.values()) {
            if (d.world.equals(wn) && ((int) Math.floor(d.x)) >> 4 == chunk.getX()
                    && ((int) Math.floor(d.z)) >> 4 == chunk.getZ()) {
                return true;
            }
        }
        return false;
    }

    public void validateChunk(Chunk chunk) {
        boolean changed = false;
        for (NpcData d : npcs.values()) {
            if (!d.world.equals(chunk.getWorld().getName())) continue;
            if (((int) Math.floor(d.x)) >> 4 != chunk.getX() || ((int) Math.floor(d.z)) >> 4 != chunk.getZ()) continue;
            changed |= validate(d);
        }
        if (changed) save();
    }

    private boolean validate(NpcData d) {
        World w = Bukkit.getWorld(d.world);
        if (w == null) return false;
        int cx = ((int) Math.floor(d.x)) >> 4;
        int cz = ((int) Math.floor(d.z)) >> 4;
        if (!w.isChunkLoaded(cx, cz)) return false;
        Chunk chunk = w.getChunkAt(cx, cz);
        if (!chunk.isEntitiesLoaded()) return false;
        Location target = d.location();
        if (target == null) return false;

        Entity current = d.entity == null ? null : Bukkit.getEntity(d.entity);
        if (current != null && (!current.isValid() || !isNpc(current))) current = null;

        boolean changed = false;
        // Ayni id'li kopyalari temizle / kaybolan entity'yi bul
        for (Entity e : chunk.getEntities()) {
            if (!isNpc(e) || !d.id.equals(npcId(e))) continue;
            if (current == null && e.isValid()) {
                current = e;
                d.entity = e.getUniqueId();
                changed = true;
            } else if (e != current) {
                e.remove();
            }
        }
        if (current == null) {
            Entity e = spawn(d, target);
            if (e != null) fill(d, e);
            return e != null || changed;
        }
        if (current.getType() != d.type) {
            current.remove();
            Entity e = spawn(d, target);
            if (e != null) fill(d, e);
            return true;
        }
        Location l = current.getLocation();
        float yawDiff = Math.abs(Location.normalizeYaw(l.getYaw() - d.yaw));
        if (!w.equals(l.getWorld()) || l.distanceSquared(target) > 0.0025 || yawDiff > 0.5f) {
            current.teleport(target);
            current.setRotation(d.yaw, 0f);
        }
        if (current.getFireTicks() > 0) current.setFireTicks(0);
        String name = Msg.color(plugin.getConfig().getString("npc.name", "&6&lDUEL SIRASI"));
        if (!name.equals(current.getCustomName())) current.setCustomName(name);
        return fill(d, current) || changed;
    }
}
