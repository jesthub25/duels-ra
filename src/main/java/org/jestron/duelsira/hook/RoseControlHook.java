package org.jestron.duelsira.hook;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jestron.duelsira.DuelSira;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Level;

/**
 * RoseAC'nin hile kontrolu (SS) sorgusu. RoseAC kurulu olmayabilir: yansimayla baglanilir.
 * RoseAC yeniden yuklenirse bag kendiliginden yenilenir; uymayan surumde bir kez uyarilir.
 */
public final class RoseControlHook {

    private final DuelSira plugin;
    private Plugin bound;
    private Method controls;
    private Method ofPlayer;
    private Method byStaff;

    public RoseControlHook(DuelSira plugin) {
        this.plugin = plugin;
    }

    private boolean ready() {
        Plugin rose = Bukkit.getPluginManager().getPlugin("RoseAC");
        if (rose == null || !rose.isEnabled()) return false;
        if (rose != bound) {
            bound = rose;
            controls = null;
            try {
                Method c = rose.getClass().getMethod("controls");
                ofPlayer = c.getReturnType().getMethod("of", UUID.class);
                byStaff = c.getReturnType().getMethod("by", Player.class);
                controls = c;
                plugin.getLogger().info("RoseAC " + rose.getDescription().getVersion() + " hile kontrolune baglanildi.");
            } catch (ReflectiveOperationException | LinkageError e) {
                plugin.getLogger().warning("RoseAC hile kontrolune baglanilamadi (surum uymuyor): " + e);
            }
        }
        return controls != null;
    }

    /** Oyuncu su an hile kontrolunde mi, ya da kontrolu yapan yetkili mi. */
    public boolean isInControl(Player p) {
        if (!ready()) return false;
        try {
            Object c = controls.invoke(bound);
            return c != null && (ofPlayer.invoke(c, p.getUniqueId()) != null || byStaff.invoke(c, p) != null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            controls = null;
            plugin.getLogger().log(Level.WARNING, "RoseAC hile kontrolu sorulamadi, baglanti kapatildi.", e);
            return false;
        }
    }
}
