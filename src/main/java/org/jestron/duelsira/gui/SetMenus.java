package org.jestron.duelsira.gui;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jestron.duelsira.DuelSira;
import org.jestron.duelsira.set.GearSet;
import org.jestron.duelsira.set.SetManager;
import org.jestron.duelsira.util.ItemBuilder;
import org.jestron.duelsira.util.Msg;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** /duelsira set: duel sirasi setlerini ekleme, duzenleme, silme. */
public final class SetMenus implements Listener {

    private static final int PER_PAGE = 45;
    private static final long INPUT_MS = 60_000L;

    private record Input(Consumer<String> use, long until) {
    }

    private final DuelSira plugin;
    private final SetManager sets;
    /** Sohbetten ad beklenenler (sohbet olayi baska thread'de gelir). */
    private final Map<UUID, Input> inputs = new ConcurrentHashMap<>();

    public SetMenus(DuelSira plugin) {
        this.plugin = plugin;
        this.sets = plugin.getSetManager();
    }

    // ================================================================== Ad sorma

    private void ask(Player p, Consumer<String> use) {
        p.closeInventory();
        inputs.put(p.getUniqueId(), new Input(use, System.currentTimeMillis() + INPUT_MS));
        Msg.send(p, "set-ask-name");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        Input in = inputs.remove(p.getUniqueId());
        if (in == null || System.currentTimeMillis() > in.until) return;
        e.setCancelled(true);
        String text = e.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) return;
            if (ChatColor.stripColor(text).equalsIgnoreCase("iptal")) {
                Msg.send(p, "set-input-cancelled");
                openList(p, 0);
            } else {
                in.use.accept(text);
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        inputs.remove(e.getPlayer().getUniqueId());
    }

    /** Seti olusturup duzenleme menusunu acar. */
    public void create(Player p, String name) {
        String error = sets.checkName(name, null);
        if (error != null) {
            Msg.send(p, error, "set", name);
            return;
        }
        GearSet s = sets.create(name);
        Msg.send(p, "set-created", "set", s.getDisplayName());
        openEdit(p, s);
    }

    // ================================================================== Liste

    public void openList(Player p, int page) {
        new ListMenu(page).open(p);
    }

    private final class ListMenu extends Menu {
        ListMenu(int wanted) {
            super(6, Msg.raw("gui-sets-title"));
            List<GearSet> all = new ArrayList<>(sets.getSets());
            int last = Math.max(0, (all.size() - 1) / PER_PAGE);
            int page = Math.max(0, Math.min(last, wanted));
            for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < all.size(); i++) {
                GearSet s = all.get(page * PER_PAGE + i);
                set(i, icon(s), p -> openEdit(p, s));
            }
            ItemStack filler = ItemBuilder.filler(Material.BLACK_STAINED_GLASS_PANE);
            for (int i = PER_PAGE; i < 54; i++) set(i, filler);
            if (page > 0) set(45, new ItemBuilder(Material.ARROW).name(Msg.raw("gui-prev")).build(), p -> openList(p, page - 1));
            if (page < last) set(53, new ItemBuilder(Material.ARROW).name(Msg.raw("gui-next")).build(), p -> openList(p, page + 1));
            set(47, new ItemBuilder(Material.COMPARATOR).name(Msg.raw("gui-sets-min", "count", sets.minPieces()))
                    .lore(Msg.raw("gui-sets-min-lore"), "", Msg.raw("gui-click-change")).build(), p -> {
                plugin.getConfig().set("queue.sets.min-pieces", sets.minPieces() % 4 + 1);
                plugin.saveConfig();
                plugin.getQueueManager().recheckAll();
                openList(p, page);
            });
            set(49, new ItemBuilder(Material.LIME_DYE).name(Msg.raw("gui-sets-new")).lore(Msg.raw("gui-sets-new-lore")).build(),
                    p -> ask(p, name -> create(p, name)));
            set(51, new ItemBuilder(Material.BARRIER).name(Msg.raw("gui-close")).build(), Player::closeInventory);
        }

        private ItemStack icon(GearSet s) {
            ItemStack base = s.getPieces().isEmpty() ? new ItemStack(Material.ARMOR_STAND) : s.getPieces().get(0).clone();
            ItemMeta m = base.getItemMeta();
            if (m != null) {
                m.setDisplayName(s.getDisplayName());
                List<String> lore = new ArrayList<>();
                lore.add(Msg.raw("gui-sets-count", "count", s.getPieces().size()));
                if (s.getPieces().isEmpty()) lore.add(Msg.raw("gui-sets-empty"));
                lore.add("");
                lore.add(Msg.raw("gui-sets-edit"));
                m.setLore(lore);
                m.addItemFlags(org.bukkit.inventory.ItemFlag.values());
                base.setItemMeta(m);
            }
            return base;
        }
    }

    // ================================================================== Duzenleme

    public void openEdit(Player p, GearSet s) {
        new EditMenu(s).open(p);
    }

    /** Parcalar 0-35. Kendi envanterindeki zirha tiklayinca kopyasi eklenir, menudeki parcaya tiklayinca cikarilir. */
    private final class EditMenu extends Menu {
        private final GearSet set;
        private boolean sure;

        EditMenu(GearSet s) {
            super(6, Msg.raw("gui-set-title", "set", s.getPlainName()));
            this.set = s;
            draw();
        }

        private void draw() {
            for (int i = 0; i < SetManager.MAX_PIECES; i++) {
                int at = i;
                if (i < set.getPieces().size()) set(i, piece(set.getPieces().get(i)), p -> {
                    sets.removePiece(set, at);
                    draw();
                });
                else set(i, null);
            }
            ItemStack filler = ItemBuilder.filler(Material.BLACK_STAINED_GLASS_PANE);
            for (int i = SetManager.MAX_PIECES; i < 54; i++) set(i, filler);
            set(40, new ItemBuilder(Material.BOOK).name(Msg.raw("gui-set-help")).lore(Msg.raw("gui-set-help-1"),
                    Msg.raw("gui-set-help-2"), Msg.raw("gui-set-help-3"), Msg.raw("gui-set-help-4")).build());
            set(45, new ItemBuilder(Material.ARROW).name(Msg.raw("gui-back")).build(), p -> openList(p, 0));
            set(47, new ItemBuilder(Material.ARMOR_STAND).name(Msg.raw("gui-set-worn")).lore(Msg.raw("gui-set-worn-lore")).build(), this::addWorn);
            set(51, new ItemBuilder(Material.NAME_TAG).name(Msg.raw("gui-set-rename")).build(), p -> ask(p, name -> {
                String error = sets.byId(set.getId()) != set ? "set-not-found" : sets.checkName(name, set);
                if (error != null) {
                    Msg.send(p, error, "set", name);
                    return;
                }
                sets.rename(set, name);
                openEdit(p, set);
            }));
            set(53, new ItemBuilder(Material.LAVA_BUCKET).name(Msg.raw(sure ? "gui-set-delete-sure" : "gui-set-delete")).build(), p -> {
                if (!sure) {
                    sure = true;
                    draw();
                    return;
                }
                sets.delete(set);
                Msg.send(p, "set-deleted", "set", set.getDisplayName());
                openList(p, 0);
            });
        }

        private ItemStack piece(ItemStack item) {
            ItemStack show = item.clone();
            ItemMeta m = show.getItemMeta();
            if (m != null) {
                List<String> lore = m.hasLore() && m.getLore() != null ? new ArrayList<>(m.getLore()) : new ArrayList<>();
                lore.add("");
                lore.add(Msg.raw("gui-set-remove"));
                m.setLore(lore);
                show.setItemMeta(m);
            }
            return show;
        }

        private void addWorn(Player p) {
            int added = 0;
            for (ItemStack i : p.getInventory().getArmorContents()) {
                if (i == null || i.getType().isAir()) continue;
                if (add(p, i, true)) added++;
            }
            Msg.send(p, "set-worn-added", "count", added, "set", set.getDisplayName());
            draw();
        }

        @Override
        void handleOwnClick(Player p, ItemStack item) {
            if (add(p, item, false)) draw();
        }

        private boolean add(Player p, ItemStack item, boolean worn) {
            if (sets.byId(set.getId()) != set) { // baska yetkili sildi
                Msg.send(p, "set-not-found", "set", set.getPlainName());
                return false;
            }
            GearSet owner = sets.owner(item);
            switch (sets.addPiece(set, item, worn)) {
                case OK -> {
                    return true;
                }
                case NOT_ARMOR -> Msg.send(p, "set-not-armor");
                case SAME -> Msg.send(p, "set-piece-same");
                case OTHER_SET -> Msg.send(p, "set-piece-other", "set", owner == null ? "?" : owner.getDisplayName());
                case FULL -> Msg.send(p, "set-full", "max", SetManager.MAX_PIECES);
            }
            return false;
        }
    }
}
