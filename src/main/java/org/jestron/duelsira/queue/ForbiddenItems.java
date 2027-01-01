package org.jestron.duelsira.queue;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jestron.duelsira.DuelSira;
import org.jestron.duelsira.util.Msg;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Duel sirasinda envanterde bulunamayacak esyalar (shulker vb.). */
final class ForbiddenItems {

    private final DuelSira plugin;
    private final Set<Material> types = EnumSet.noneOf(Material.class);
    private Object loadedFrom;

    ForbiddenItems(DuelSira plugin) {
        this.plugin = plugin;
    }

    /** Liste yalnizca config yeniden yuklenince cozulur. SHULKER_BOX yazmak butun renkleri kapsar. */
    private void refresh() {
        Object cfg = plugin.getConfig();
        if (cfg == loadedFrom) return;
        loadedFrom = cfg;
        types.clear();
        List<String> names = plugin.getConfig().getStringList("queue.forbidden-items");
        for (Material m : Material.values()) {
            if (m.name().startsWith("LEGACY_")) continue;
            for (String n : names) {
                String want = n.trim().toUpperCase(Locale.ROOT).replace("MINECRAFT:", "");
                if (!want.isEmpty() && (m.name().equals(want) || m.name().endsWith("_" + want))) types.add(m);
            }
        }
    }

    /** @return yasakli esyanin adi ya da null. Imlec ve 2x2 uretim gozu de bakilir. */
    String find(Player p) {
        refresh();
        if (types.isEmpty()) return null;
        for (ItemStack i : p.getInventory().getContents()) {
            if (i != null && types.contains(i.getType())) return name(i.getType());
        }
        ItemStack cursor = p.getItemOnCursor();
        if (cursor != null && types.contains(cursor.getType())) return name(cursor.getType());
        Inventory top = p.getOpenInventory().getTopInventory();
        if (top.getType() == InventoryType.CRAFTING) {
            for (ItemStack i : top.getContents()) {
                if (i != null && types.contains(i.getType())) return name(i.getType());
            }
        }
        return null;
    }

    private static String name(Material m) {
        if (m.name().endsWith("SHULKER_BOX")) return Msg.raw("item-shulker");
        if (m.name().endsWith("BUNDLE")) return Msg.raw("item-bundle");
        return m.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
