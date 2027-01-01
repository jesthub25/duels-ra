package org.jestron.duelsira.queue;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.jestron.duelsira.DuelSira;
import org.jestron.duelsira.arena.Arena;
import org.jestron.duelsira.duel.DuelInstance;
import org.jestron.duelsira.duel.DuelManager;
import org.jestron.duelsira.hook.WorldGuardHook;
import org.jestron.duelsira.set.Gear;
import org.jestron.duelsira.set.GearSet;
import org.jestron.duelsira.set.SetManager;
import org.jestron.duelsira.util.Msg;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Duel sirasi.
 * - Siraya girmek/kalmak icin WorldGuard pvp=deny bolgede olmak gerekir.
 * - Her set (/duelsira set) ayri bir siradir. Oyuncu en cok parcasini giydigi setin sirasina girer ve parca sayisina
 *   bakilmadan o siradaki ilk kisiyle eslesir. Hic set eklenmediyse tek sira vardir.
 * - Envanterinde yasakli esya (shulker) olan giremez; siradayken alirsa cikarilir. Duel baslayinca ve siradan cikinca bakilmaz.
 * - Eslesen iki oyuncuya sohbette [EVET] [HAYIR] sorulur.
 * - Ikisi de kabul ederse rastgele bos arenada duel baslar (varsayilan Kuvvet I, sadece admin degistirir).
 * - Reddeden siradan cikar; karsi taraf siranin basina geri alinir.
 * - Reddeden, reddettigi oyuncuyla en az bir kez baska biriyle eslesmeden tekrar eslesmez.
 * - Sure icinde yanit vermeyen taraf(lar) siradan cikarilir.
 * Tum metotlar ana thread'den cagrilir.
 */
public final class QueueManager {

    public static final class Match {
        final UUID a, b;
        final Arena arena;
        final Set<UUID> accepted = new HashSet<>(2);
        BukkitTask timeout;
        boolean closed;

        Match(UUID a, UUID b, Arena arena) {
            this.a = a;
            this.b = b;
            this.arena = arena;
        }

        public UUID other(UUID u) {
            return a.equals(u) ? b : a;
        }

        public boolean isClosed() {
            return closed;
        }
    }

    private final DuelSira plugin;
    private final WorldGuardHook worldGuard;
    private final LinkedList<UUID> queue = new LinkedList<>();
    private final Set<UUID> queued = new HashSet<>();
    private final Map<UUID, Match> matches = new HashMap<>();
    /** oyuncu -> reddettigi oyuncu */
    private final Map<UUID, UUID> declineBlock = new HashMap<>();
    private final Map<UUID, Long> clickCooldown = new HashMap<>();
    private final ForbiddenItems forbidden;
    /** Siradaki/eslesmedeki oyuncularin baskin seti. */
    private final Map<UUID, Gear> gear = new HashMap<>();
    /** Seti eksik kalanlar: zirh degistirirken hemen atilmasin. */
    private final Map<UUID, Long> noSetSince = new HashMap<>();
    private final Set<UUID> changedInventories = new HashSet<>();
    private boolean inspectScheduled;
    private boolean slotEvents;
    private BukkitTask tickTask;
    private static final long NO_SET_GRACE_MS = 3000L;
    private boolean matchScheduled;
    private int tickCounter;

    public QueueManager(DuelSira plugin, WorldGuardHook worldGuard) {
        this.plugin = plugin;
        this.worldGuard = worldGuard;
        this.forbidden = new ForbiddenItems(plugin);
    }

    public void startTasks() {
        tickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    // ================================================================== Sorgular

    public boolean isQueued(UUID u) {
        return queued.contains(u);
    }

    public boolean isInMatch(UUID u) {
        return matches.containsKey(u);
    }

    /** Hareket dinleyicisinin hizli filtresi. */
    public boolean isTracked(UUID u) {
        return queued.contains(u) || matches.containsKey(u);
    }

    public boolean isEmpty() {
        return queued.isEmpty() && matches.isEmpty();
    }

    public int size() {
        return queue.size();
    }

    // ================================================================== Giris / cikis

    /** NPC'ye sag tik: sirada degilse girer, siradaysa cikar. */
    public void handleNpcClick(Player p) {
        long now = System.currentTimeMillis();
        long cd = Math.max(0L, plugin.getConfig().getLong("queue.click-cooldown-ms", 1000L));
        Long last = clickCooldown.get(p.getUniqueId());
        if (last != null && now - last < cd) return;
        clickCooldown.put(p.getUniqueId(), now);

        UUID u = p.getUniqueId();
        if (matches.containsKey(u)) {
            Msg.send(p, "queue-respond-first");
            return;
        }
        if (queued.contains(u)) {
            leave(p);
            return;
        }
        join(p);
    }

    public void join(Player p) {
        UUID u = p.getUniqueId();
        if (!p.hasPermission("duelsira.use")) {
            Msg.send(p, "no-permission");
            return;
        }
        if (queued.contains(u)) {
            Msg.send(p, "queue-already");
            return;
        }
        if (matches.containsKey(u)) {
            Msg.send(p, "queue-respond-first");
            return;
        }
        DuelManager dm = plugin.getDuelManager();
        if (dm.isInDuel(u)) {
            Msg.send(p, "you-are-busy");
            return;
        }
        if (plugin.isInControl(p)) {
            Msg.send(p, "you-in-control");
            return;
        }
        if (!worldGuard.isPvpDenied(p)) {
            Msg.send(p, "queue-need-safe-region");
            return;
        }
        if (!plugin.getArenaManager().hasReadyArena()) {
            Msg.send(p, "queue-no-arena");
            return;
        }
        String item = forbidden.find(p);
        if (item != null) {
            Msg.send(p, "queue-forbidden-item", "item", item);
            return;
        }
        SetManager sets = plugin.getSetManager();
        Gear g = sets.isActive() ? sets.read(p) : null;
        if (g == null && sets.isActive()) {
            StringBuilder names = new StringBuilder();
            for (GearSet s : sets.getSets()) {
                if (s.getPieces().isEmpty()) continue;
                if (names.length() > 0) names.append(ChatColor.GRAY).append(", ");
                names.append(s.getDisplayName());
            }
            Msg.send(p, "queue-need-set", "count", sets.minPieces(), "sets", names);
            return;
        }
        remember(u, g);
        queue.addLast(u);
        queued.add(u);
        if (g == null) Msg.send(p, "queue-joined", "size", queue.size());
        else Msg.send(p, "queue-group-joined", "set", g.names(), "size", groupSize(g));
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1.2f);
        if (!plugin.getArenaManager().hasFreeArena()) {
            Msg.send(p, "queue-arenas-full");
        }
        tryMatch();
        if (queued.contains(u)) tellBlocked(p);
    }

    /** Ayni siradaki tek aday(lar) reddedilen kisiyse ikisine de neden eslesmediklerini soyler. */
    private void tellBlocked(Player p) {
        UUID u = p.getUniqueId();
        Player rejected = null;
        for (UUID v : queue) {
            if (v.equals(u) || !sameGroup(u, v)) continue;
            if (!declined(u, v)) return; // baska aday var, arena bekleniyor
            rejected = Bukkit.getPlayer(v);
        }
        if (rejected == null) return;
        Msg.send(p, "queue-declined-before", "player", rejected.getName());
        Msg.send(rejected, "queue-declined-before", "player", p.getName());
    }

    private int groupSize(Gear g) {
        int n = 0;
        for (UUID v : queue) if (g.shares(gear.get(v))) n++;
        return n;
    }

    public void leave(Player p) {
        UUID u = p.getUniqueId();
        Match m = matches.get(u);
        if (m != null) {
            Msg.send(p, "queue-left");
            cancelMatchByLeaver(m, u);
            return;
        }
        if (removeFromQueue(u)) {
            Msg.send(p, "queue-left");
        } else {
            Msg.send(p, "queue-not-in");
        }
    }

    private boolean removeFromQueue(UUID u) {
        if (!queued.remove(u)) return false;
        queue.remove(u);
        return true;
    }

    /** Duel basliyor: ikisi de siradan ve eslesmeden cikar. */
    public void removeBecauseDuelStarted(Player... starting) {
        for (Player p : starting) {
            if (removeFromQueue(p.getUniqueId())) Msg.send(p, "queue-left-duel");
        }
        for (Player p : starting) {
            Match m = matches.get(p.getUniqueId());
            if (m != null) cancelMatchByLeaver(m, p.getUniqueId());
        }
    }

    /** RoseAC hile kontrolune alindi: siradan ya da eslesmeden cikar. */
    public void pullForControl(Player p) {
        UUID u = p.getUniqueId();
        Match m = matches.get(u);
        if (m == null && !removeFromQueue(u)) return;
        Msg.send(p, "queue-left-control");
        if (m != null) cancelMatchByLeaver(m, u);
    }

    public void handleQuit(Player p) {
        UUID u = p.getUniqueId();
        clickCooldown.remove(u);
        Match m = matches.get(u);
        if (m != null) {
            cancelMatchByLeaver(m, u);
        }
        removeFromQueue(u);
    }

    /** Oyuncu hareket etti / isinlandi: pvp acik bolgeye girdiyse siradan at. */
    public void checkRegion(Player p) {
        checkRegion(p, p.getLocation());
    }

    public void checkRegion(Player p, org.bukkit.Location loc) {
        UUID u = p.getUniqueId();
        if (!isTracked(u)) return;
        if (worldGuard.isPvpDenied(p, loc)) return;
        Match m = matches.get(u);
        if (m != null) {
            Msg.send(p, "queue-left-pvp");
            cancelMatchByLeaver(m, u);
            return;
        }
        if (removeFromQueue(u)) {
            Msg.send(p, "queue-left-pvp");
        }
    }

    // ================================================================== Set ve yasakli esya

    /** Paper'in envanter olayi varsa saniyelik taramaya gerek kalmaz. */
    public void setSlotEvents(boolean on) {
        this.slotEvents = on;
    }

    private void remember(UUID u, Gear g) {
        noSetSince.remove(u);
        if (g == null) gear.remove(u);
        else gear.put(u, g);
    }

    /** Siradaki oyuncunun envanteri degisti; ayni tick'teki degisiklikler tek seferde bakilir. */
    public void inventoryChanged(Player p) {
        if (!isTracked(p.getUniqueId())) return;
        changedInventories.add(p.getUniqueId());
        if (inspectScheduled || !plugin.isEnabled()) return;
        inspectScheduled = true;
        Bukkit.getScheduler().runTask(plugin, () -> {
            inspectScheduled = false;
            Set<UUID> now = new HashSet<>(changedInventories);
            changedInventories.clear();
            for (UUID u : now) {
                Player q = Bukkit.getPlayer(u);
                if (q != null) inspect(q, false);
            }
        });
    }

    /** Setler ya da ayarlar degisti. */
    public void recheckAll() {
        Set<UUID> all = new HashSet<>(queued);
        all.addAll(matches.keySet());
        for (UUID u : all) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) inventoryChanged(p);
        }
    }

    /**
     * Siradaki/eslesmedeki oyuncunun envanterine ve setine bakar; uymuyorsa cikarir.
     *
     * @param strict set eksikse bekleme suresi taninmaz (duel baslamak uzere)
     * @return hala sirada/eslesmede mi
     */
    private boolean inspect(Player p, boolean strict) {
        UUID u = p.getUniqueId();
        if (!isTracked(u)) return false;
        String item = forbidden.find(p);
        if (item != null) {
            Msg.send(p, "queue-left-item", "item", item);
            drop(u);
            return false;
        }
        if (!plugin.getSetManager().isActive()) {
            remember(u, null);
            return true;
        }
        Gear before = gear.get(u);
        Gear now = plugin.getSetManager().read(p);
        if (now == null) {
            gear.remove(u); // bu halde eslesemez
            long since = noSetSince.computeIfAbsent(u, k -> System.currentTimeMillis());
            if (!strict && System.currentTimeMillis() - since < NO_SET_GRACE_MS) return true;
            Msg.send(p, "queue-left-set");
            drop(u);
            return false;
        }
        remember(u, now);
        Match m = matches.get(u);
        if (m != null) {
            Gear other = gear.get(m.other(u));
            if (other != null && !now.shares(other)) {
                Msg.send(p, "queue-left-set-changed");
                drop(u);
                return false;
            }
        } else if (!now.equals(before)) {
            if (before == null || !now.top().equals(before.top())) {
                Msg.send(p, "queue-group-changed", "set", now.names(), "size", groupSize(now));
            }
            onArenaFreed(); // eslesmeyi bir sonraki tick'te yeniden dene
        }
        return true;
    }

    private void drop(UUID u) {
        noSetSince.remove(u);
        Match m = matches.get(u);
        if (m != null) cancelMatchByLeaver(m, u);
        else removeFromQueue(u);
    }

    /** Duel baslamadan son bakis: menudeki, imlecteki esyalar da envantere donmus olsun. */
    private boolean readyToFight(Player p) {
        p.closeInventory();
        return inspect(p, true);
    }

    // ================================================================== Eslesme

    public void onArenaFreed() {
        if (matchScheduled || !plugin.isEnabled()) return;
        matchScheduled = true;
        Bukkit.getScheduler().runTask(plugin, () -> {
            matchScheduled = false;
            tryMatch();
        });
    }

    private boolean compatible(UUID x, UUID y) {
        return !declined(x, y) && sameGroup(x, y);
    }

    private boolean declined(UUID x, UUID y) {
        return y.equals(declineBlock.get(x)) || x.equals(declineBlock.get(y));
    }

    private boolean sameGroup(UUID x, UUID y) {
        if (!plugin.getSetManager().isActive()) return true;
        Gear g = gear.get(x);
        return g != null && g.shares(gear.get(y));
    }

    public void tryMatch() {
        while (queue.size() >= 2) {
            // gecersiz kayitlari temizle
            for (Iterator<UUID> it = queue.iterator(); it.hasNext(); ) {
                UUID u = it.next();
                Player p = Bukkit.getPlayer(u);
                if (p == null || plugin.getDuelManager().isInDuel(u)) {
                    it.remove();
                    queued.remove(u);
                }
            }
            if (queue.size() < 2) return;

            UUID first = null, second = null;
            // En uzun bekleyen, kendi sirasindaki ilk uygun kisiyle
            List<UUID> waiting = new ArrayList<>(queue);
            for (int i = 0; i < waiting.size() && first == null; i++) {
                UUID x = waiting.get(i);
                for (int j = i + 1; j < waiting.size() && first == null; j++) {
                    if (compatible(x, waiting.get(j))) {
                        first = x;
                        second = waiting.get(j);
                    }
                }
            }
            if (first == null) return;

            if (plugin.getDuelManager().atCapacity()) return;
            Arena arena = plugin.getArenaManager().findRandomFree();
            if (arena == null) return; // arenalar dolu: periyodik action bar uyarir

            removeFromQueue(first);
            removeFromQueue(second);
            propose(first, second, arena);
        }
    }

    private void propose(UUID ua, UUID ub, Arena arena) {
        Player pa = Bukkit.getPlayer(ua);
        Player pb = Bukkit.getPlayer(ub);
        if (pa == null || pb == null) return;

        plugin.getArenaManager().reserve(arena);
        // Baska biriyle eslesti -> eski red engeli kalkar
        declineBlock.remove(ua);
        declineBlock.remove(ub);

        Match m = new Match(ua, ub, arena);
        matches.put(ua, m);
        matches.put(ub, m);

        int seconds = Math.max(5, plugin.getConfig().getInt("queue.response-time", 15));
        m.timeout = Bukkit.getScheduler().runTaskLater(plugin, () -> onTimeout(m), seconds * 20L);

        sendProposal(pa, pb, seconds);
        sendProposal(pb, pa, seconds);
    }

    private void sendProposal(Player to, Player opponent, int seconds) {
        Msg.send(to, "queue-matched", "player", opponent.getName());
        to.spigot().sendMessage(DuelManager.buttons(
                DuelManager.button(Msg.raw("button-yes"), "/duelsira evet", Msg.raw("button-yes-hover")),
                DuelManager.button(Msg.raw("button-no"), "/duelsira hayir", Msg.raw("button-no-hover"))));
        Msg.send(to, "queue-respond-time", "seconds", seconds);
        to.playSound(to.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
    }

    public void respond(Player p, boolean accept) {
        UUID u = p.getUniqueId();
        Match m = matches.get(u);
        if (m == null || m.closed) {
            Msg.send(p, "queue-no-match");
            return;
        }
        Player other = Bukkit.getPlayer(m.other(u));
        if (!accept) {
            closeMatch(m);
            declineBlock.put(u, m.other(u));
            Msg.send(p, "queue-you-declined");
            if (other != null) {
                Msg.send(other, "queue-opponent-declined", "player", p.getName());
                requeueFront(other);
            }
            plugin.getArenaManager().unreserve(m.arena);
            tryMatch();
            return;
        }
        if (!inspect(p, true)) return;
        if (!m.accepted.add(u)) {
            Msg.send(p, "queue-already-accepted");
            return;
        }
        Msg.send(p, "queue-you-accepted");
        if (other != null) Msg.send(other, "queue-opponent-accepted", "player", p.getName());
        if (m.accepted.size() == 2) startMatch(m);
    }

    private void onTimeout(Match m) {
        if (m.closed) return;
        closeMatch(m);
        for (UUID u : new UUID[]{m.a, m.b}) {
            Player p = Bukkit.getPlayer(u);
            if (m.accepted.contains(u)) {
                if (p != null) {
                    Msg.send(p, "queue-opponent-timeout");
                    requeueFront(p);
                }
            } else {
                if (p != null) Msg.send(p, "queue-timeout-removed");
            }
        }
        plugin.getArenaManager().unreserve(m.arena);
        tryMatch();
    }

    /** Eslesmedeki bir oyuncu cikti / pvp bolgesine girdi / baska duel'e girdi. */
    private void cancelMatchByLeaver(Match m, UUID leaver) {
        if (m.closed) return;
        closeMatch(m);
        Player other = Bukkit.getPlayer(m.other(leaver));
        if (other != null) {
            Msg.send(other, "queue-opponent-left");
            requeueFront(other);
        }
        plugin.getArenaManager().unreserve(m.arena);
        tryMatch();
    }

    private void startMatch(Match m) {
        Player pa = Bukkit.getPlayer(m.a);
        Player pb = Bukkit.getPlayer(m.b);
        // Biri cikarilirsa eslesme kapanir ve digeri siranin basina doner
        if (pa != null && !readyToFight(pa) || pb != null && !readyToFight(pb) || m.closed) return;
        closeMatch(m);
        boolean started = false;
        if (pa != null && pb != null && m.arena.getState() == Arena.State.RESERVED) {
            started = plugin.getDuelManager().startDuel(pa, pb, m.arena, null,
                    plugin.getConfig().getBoolean("queue.items-drop", true),
                    plugin.getConfig().getBoolean("queue.strength", true), DuelInstance.Type.QUEUE);
        }
        if (!started) {
            if (m.arena.getState() == Arena.State.RESERVED) {
                plugin.getArenaManager().unreserve(m.arena);
            }
            for (Player p : new Player[]{pa, pb}) {
                if (p == null) continue;
                Msg.send(p, "queue-start-failed");
                requeueFront(p);
            }
            tryMatch();
        }
    }

    private void closeMatch(Match m) {
        m.closed = true;
        if (m.timeout != null) {
            m.timeout.cancel();
            m.timeout = null;
        }
        matches.remove(m.a, m);
        matches.remove(m.b, m);
    }

    private void requeueFront(Player p) {
        UUID u = p.getUniqueId();
        if (!p.isOnline() || queued.contains(u) || matches.containsKey(u) || plugin.getDuelManager().isInDuel(u)) return;
        if (plugin.isInControl(p)) return;
        if (!worldGuard.isPvpDenied(p)) {
            Msg.send(p, "queue-left-pvp");
            return;
        }
        String item = forbidden.find(p);
        if (item != null) {
            Msg.send(p, "queue-left-item", "item", item);
            return;
        }
        if (plugin.getSetManager().isActive()) {
            Gear g = plugin.getSetManager().read(p);
            if (g == null) {
                Msg.send(p, "queue-left-set");
                return;
            }
            remember(u, g);
        }
        queue.addFirst(u);
        queued.add(u);
        Msg.send(p, "queue-requeued");
    }

    // ================================================================== Periyodik

    private void tick() {
        if (queued.isEmpty() && matches.isEmpty()) {
            gear.clear();
            noSetSince.clear();
            return;
        }
        tickCounter++;
        gear.keySet().removeIf(u -> !isTracked(u));
        noSetSince.keySet().removeIf(u -> !isTracked(u));
        // Paper'da yalnizca seti eksik kalanlar; 5 saniyede bir guvenlik icin herkes
        Set<UUID> look = new HashSet<>(noSetSince.keySet());
        if (!slotEvents || tickCounter % 5 == 0) {
            look.addAll(queued);
            look.addAll(matches.keySet());
        }
        for (UUID u : look) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) inspect(p, false);
        }
        // Bolge kontrolu (hareket dinleyicisinin kacirdigi durumlar, bayrak degisiklikleri)
        for (UUID u : new HashSet<>(queued)) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) {
                removeFromQueue(u);
                continue;
            }
            if (!plugin.checkControl(p)) checkRegion(p);
        }
        for (UUID u : new HashSet<>(matches.keySet())) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && !plugin.checkControl(p)) checkRegion(p);
        }
        tryMatch();
        if (tickCounter % 2 != 0) return;
        boolean free = plugin.getArenaManager().hasFreeArena();
        int pos = 0;
        int size = queue.size();
        for (UUID u : queue) {
            pos++;
            Player p = Bukkit.getPlayer(u);
            if (p == null) continue;
            if (!free) {
                Msg.actionBar(p, Msg.raw("queue-actionbar-full", "size", size));
            } else if (gear.containsKey(u)) {
                Gear g = gear.get(u);
                Msg.actionBar(p, Msg.raw("queue-group-actionbar", "set", g.names(), "size", groupSize(g)));
            } else {
                Msg.actionBar(p, Msg.raw("queue-actionbar", "position", pos, "size", size));
            }
        }
    }

    public void shutdown() {
        if (tickTask != null) tickTask.cancel();
        for (Match m : new HashSet<>(matches.values())) {
            m.closed = true;
            if (m.timeout != null) m.timeout.cancel();
        }
        matches.clear();
        queue.clear();
        queued.clear();
        gear.clear();
        noSetSince.clear();
        changedInventories.clear();
    }
}
