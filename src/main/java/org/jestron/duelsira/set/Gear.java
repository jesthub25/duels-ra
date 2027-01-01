package org.jestron.duelsira.set;

import org.bukkit.ChatColor;

import java.util.List;

/**
 * Oyuncunun uzerindeki baskin set: en cok parcasi giyili olan. Esitlikte hepsi baskin sayilir.
 *
 * @param top    baskin set(ler)
 * @param pieces baskin setten giyili parca sayisi
 */
public record Gear(List<GearSet> top, int pieces) {

    /** Ayni sete sahipler mi. */
    public boolean shares(Gear other) {
        if (other == null) return false;
        for (GearSet s : top) {
            if (other.top.contains(s)) return true;
        }
        return false;
    }

    public String names() {
        StringBuilder b = new StringBuilder();
        for (GearSet s : top) {
            if (b.length() > 0) b.append(ChatColor.GRAY).append(" / ");
            b.append(s.getDisplayName());
        }
        return b.toString();
    }
}
