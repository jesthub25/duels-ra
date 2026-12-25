package org.jestron.duelsira.hook;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * HubThat'te ayarli yer. HubThat dunya basina bir spawn (spawn.yml) ve sunucu basina bir hub (hub.yml) tutar.
 * Dosyalar yalnizca degisince yeniden okunur.
 */
public final class HubThatHook {

    private static final class Source {
        final String file, key;
        long stamp = -1;
        ConfigurationSection section;

        Source(String file, String key) {
            this.file = file;
            this.key = key;
        }

        ConfigurationSection read(File folder) {
            File f = new File(folder, file);
            long now = f.lastModified(); // yoksa 0
            if (now != stamp) {
                stamp = now;
                section = now == 0 ? null : YamlConfiguration.loadConfiguration(f).getConfigurationSection(key);
            }
            return section;
        }
    }

    private final Source spawn = new Source("spawn.yml", "spawn");
    private final Source hub = new Source("hub.yml", "hub");

    /**
     * Once bu dunyanin spawn'i, sonra hub, sonra baska dunyalarin spawn'i.
     *
     * @param usable yer kullanilabilir mi (ornegin arenanin icinde degil)
     * @return HubThat yoksa ya da ayarli yer yoksa null
     */
    public Location find(World from, Predicate<Location> usable) {
        Plugin p = Bukkit.getPluginManager().getPlugin("HubThat");
        if (p == null || !p.isEnabled()) return null;
        List<Location> all = new ArrayList<>();
        ConfigurationSection s = spawn.read(p.getDataFolder());
        ConfigurationSection h = hub.read(p.getDataFolder());
        if (s != null && from != null) add(all, s, "." + from.getName());
        if (h != null) add(all, h, "");
        ConfigurationSection worlds = s == null ? null : s.getConfigurationSection("world");
        if (worlds != null) {
            for (String k : worlds.getKeys(true)) add(all, s, "." + k);
        }
        for (Location l : all) {
            if (usable.test(l)) return l;
        }
        return null;
    }

    private static void add(List<Location> to, ConfigurationSection s, String end) {
        String name = s.isString("world" + end) ? s.getString("world" + end) : null;
        World w = name == null || name.isBlank() ? null : Bukkit.getWorld(name);
        if (w == null) return;
        to.add(new Location(w, s.getDouble("x" + end), s.getDouble("y" + end), s.getDouble("z" + end),
                (float) s.getDouble("yaw" + end), (float) s.getDouble("pitch" + end)));
    }
}
