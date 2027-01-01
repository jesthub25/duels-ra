package org.jestron.duelsira.listener;

import io.papermc.paper.event.player.PlayerInventorySlotChangeEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.jestron.duelsira.queue.QueueManager;

/**
 * Siradaki oyuncunun envanterine esya girince ya da zirhi degisince haber verir; nereden geldigi fark etmez
 * (yerden alma, sandik, takas, komut). Yalnizca Paper'da kaydedilir; yoksa sira zamanlayicisi saniyede bir bakar.
 */
public final class SlotChangeListener implements Listener {

    private final QueueManager queue;

    public SlotChangeListener(QueueManager queue) {
        this.queue = queue;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSlot(PlayerInventorySlotChangeEvent e) {
        if (!queue.isEmpty()) queue.inventoryChanged(e.getPlayer());
    }
}
