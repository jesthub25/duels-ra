package org.jestron.duelsira.set;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.jestron.duelsira.DuelSira;
import org.jestron.duelsira.util.InventorySerializer;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/** Duel sirasi setleri (setler.yml) ve giyilen setin algilanmasi. Ana thread. */
public final class SetManager {

    /** Set menusunde bir sete eklenebilecek parca. */
    public static final int MAX_PIECES = 36;

    private final DuelSira plugin;
    private final File file;
    private final Map<String, GearSet> sets = new LinkedHashMap<>();
    /** Setlerde gecen turler: uymayan zirh icin esya bilgisi hic okunmaz. */
    private final Set<Material> types = EnumSet.noneOf(Material.class);

    public SetManager(DuelSira plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "setler.yml");
        load();
    }

    // ================================================================== Dosya

    public void load() {
        sets.clear();
        if (file.exists()) {
            YamlConfiguration y = new YamlConfiguration();
            try {
                y.load(file);
            } catch (IOException | InvalidConfigurationException e) {
                // Uzerine yazilmasin: elle duzeltilebilsin
                File keep = new File(file.getPath() + ".bozuk");
                plugin.getLogger().log(Level.SEVERE, "setler.yml okunamadi, kopyasi saklandi: " + keep.getName(), e);
                try {
                    Files.copy(file.toPath(), keep.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException x) {
                    plugin.getLogger().log(Level.SEVERE, "setler.yml kopyalanamadi", x);
                }
            }
            ConfigurationSection all = y.getConfigurationSection("setler");
            if (all != null) {
                for (String id : all.getKeys(false)) read(id, all);
            }
        }
        index();
        plugin.getLogger().info(sets.size() + " duel sirasi seti yuklendi.");
    }

    private void read(String id, ConfigurationSection all) {
        GearSet s = new GearSet(id, all.getString(id + ".isim", id));
        for (String data : all.getStringList(id + ".parcalar")) {
            try {
                for (ItemStack i : InventorySerializer.fromBase64(data)) {
                    if (i != null && !i.getType().isAir()) s.add(i);
                }
            } catch (RuntimeException e) {
                s.unreadable.add(data);
                plugin.getLogger().log(Level.WARNING, "'" + s.getPlainName() + "' setinin bir parcasi okunamadi", e);
            }
        }
        sets.put(id, s);
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (GearSet s : sets.values()) {
            List<String> data = new ArrayList<>(s.unreadable);
            for (ItemStack i : s.getPieces()) data.add(InventorySerializer.toBase64(new ItemStack[]{i}));
            y.set("setler." + s.getId() + ".isim", s.getName());
            y.set("setler." + s.getId() + ".parcalar", data);
        }
        File temp = new File(file.getPath() + ".yeni");
        try {
            y.save(temp);
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "setler.yml kaydedilemedi", e);
        }
    }

    private void index() {
        types.clear();
        for (GearSet s : sets.values()) {
            for (ItemStack i : s.getPieces()) types.add(i.getType());
        }
    }

    private void changed() {
        index();
        save();
        plugin.getQueueManager().recheckAll();
    }

    // ================================================================== Yonetim

    public Collection<GearSet> getSets() {
        return Collections.unmodifiableCollection(sets.values());
    }

    public GearSet byId(String id) {
        return sets.get(id);
    }

    public GearSet byName(String name) {
        String n = key(name);
        for (GearSet s : sets.values()) {
            if (key(s.getPlainName()).equals(n)) return s;
        }
        return null;
    }

    private static String key(String name) {
        // I, İ, ı ve i ayni sayilir: 'ODIN' ile 'Odin' ayni set
        return name.trim().replace('I', 'i').replace('İ', 'i').replace('ı', 'i').toLowerCase(Locale.ROOT);
    }

    /** @return hata mesajinin anahtari ya da null */
    public String checkName(String name, GearSet self) {
        String plain = new GearSet("", name).getPlainName();
        if (plain.isEmpty() || plain.length() > 32) return "set-invalid-name";
        GearSet other = byName(plain);
        return other != null && other != self ? "set-exists" : null;
    }

    public GearSet create(String name) {
        int n = 1;
        while (sets.containsKey("set" + n)) n++;
        GearSet s = new GearSet("set" + n, name.trim());
        sets.put(s.getId(), s);
        changed();
        return s;
    }

    public void rename(GearSet s, String name) {
        s.setName(name.trim());
        changed();
    }

    public void delete(GearSet s) {
        if (sets.remove(s.getId()) != null) changed();
    }

    public enum Added { OK, NOT_ARMOR, SAME, OTHER_SET, FULL }

    /** Esyanin bir kopyasini sete ekler; oyuncunun esyasi yerinde kalir. */
    public Added addPiece(GearSet s, ItemStack item, boolean worn) {
        if (item == null || item.getType().isAir() || !worn && !isArmor(item)) return Added.NOT_ARMOR;
        GearSet.Look look = GearSet.Look.of(item);
        if (s.contains(look)) return Added.SAME;
        if (owner(item) != null) return Added.OTHER_SET; // bir parca iki sete sayilirsa baskin set belirsizlesir
        if (s.getPieces().size() >= MAX_PIECES) return Added.FULL;
        s.add(item);
        changed();
        return Added.OK;
    }

    public void removePiece(GearSet s, int index) {
        if (index < 0 || index >= s.getPieces().size()) return;
        s.remove(index);
        changed();
    }

    private static boolean isArmor(ItemStack item) {
        EquipmentSlot slot = item.getType().getEquipmentSlot();
        return slot == EquipmentSlot.HEAD || slot == EquipmentSlot.CHEST || slot == EquipmentSlot.LEGS || slot == EquipmentSlot.FEET;
    }

    // ================================================================== Algilama

    /** En az bir parcali set var mi; yoksa sirada set aranmaz. */
    public boolean isActive() {
        return !types.isEmpty();
    }

    public int minPieces() {
        return Math.max(1, Math.min(4, plugin.getConfig().getInt("queue.sets.min-pieces", 1)));
    }

    /** Esyanin ait oldugu set ya da null. */
    public GearSet owner(ItemStack item) {
        if (item == null || !types.contains(item.getType())) return null;
        GearSet.Look look = GearSet.Look.of(item);
        for (GearSet s : sets.values()) {
            if (s.contains(look)) return s;
        }
        return null;
    }

    /** Uzerinde giyili zirhtan baskin set; yeterli parcasi yoksa null. */
    public Gear read(Player p) {
        Map<GearSet, Integer> counts = new LinkedHashMap<>(4);
        int max = 0;
        for (ItemStack worn : p.getInventory().getArmorContents()) {
            GearSet s = owner(worn);
            if (s != null) max = Math.max(max, counts.merge(s, 1, Integer::sum));
        }
        if (max < minPieces()) return null;
        List<GearSet> top = new ArrayList<>(1);
        for (Map.Entry<GearSet, Integer> e : counts.entrySet()) {
            if (e.getValue() == max) top.add(e.getKey());
        }
        return new Gear(top, max);
    }
}
