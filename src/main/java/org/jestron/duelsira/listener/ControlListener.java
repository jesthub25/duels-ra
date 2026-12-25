package org.jestron.duelsira.listener;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.jestron.duelsira.DuelSira;
import org.jestron.duelsira.duel.DuelManager;
import org.jestron.duelsira.queue.QueueManager;

/**
 * RoseAC hile kontrolu baglantisi. RoseAC oyuncuyu kontrol alanina isinladigi anda duel biter ya da siradan cikarilir;
 * isinlanma olmazsa (alan cok yakin, yetkili Discord'da...) duel ve sira zamanlayicilari da ayni kontrolu yapar.
 */
public final class ControlListener implements Listener {

    private final DuelSira plugin;
    private final DuelManager duels;
    private final QueueManager queue;

    public ControlListener(DuelSira plugin) {
        this.plugin = plugin;
        this.duels = plugin.getDuelManager();
        this.queue = plugin.getQueueManager();
    }

    /** Kontrol iptal edilirse RoseAC eski yerine, yani arenanin icine yollar: spawn'a cevrilir. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onReturn(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        if (!duels.wasPulled(p.getUniqueId()) || plugin.isInControl(p)) return;
        if (plugin.getArenaManager().getArenaAt(e.getTo()) == null) return;
        Location spawn = duels.spawnFor(p);
        if (spawn != null) e.setTo(spawn);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPull(PlayerTeleportEvent e) {
        if (!duels.hasActiveDuels() && queue.isEmpty()) return;
        plugin.checkControl(e.getPlayer());
    }
}
