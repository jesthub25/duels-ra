package org.jestron.duelsira.set;

import org.bukkit.ChatColor;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.jestron.duelsira.util.Msg;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Menuden eklenen zirh seti (or. Odin): bir ya da daha cok parca. Ayni yere birden fazla cesit parca eklenebilir. */
public final class GearSet {

    /**
     * Parcanin kimligi: tur, ad ve model numarasi. Buyu, dayaniklilik ve lore icerigi bakilmaz (oyuncuda degisebilir).
     *
     * @param colored adi renkli ya da bicimli mi: orste verilen duz ad renkli parcanin yerine gecmez
     * @param lore    lore'u var mi: oyuncu lore ekleyemez
     * @param dye     yalnizca adsiz deri zirhta boya rengi
     */
    record Look(Material type, String name, boolean colored, boolean lore, Integer model, Color dye) {

        static Look of(ItemStack item) {
            ItemMeta m = item.hasItemMeta() ? item.getItemMeta() : null;
            if (m == null) return new Look(item.getType(), null, false, false, null, null);
            String raw = m.hasDisplayName() ? m.getDisplayName() : null;
            String plain = raw == null ? null : ChatColor.stripColor(raw).trim();
            if (plain != null && plain.isEmpty()) plain = null;
            Color dye = plain == null && m instanceof LeatherArmorMeta l ? l.getColor() : null;
            return new Look(item.getType(), plain, plain != null && !raw.trim().equals(plain), m.hasLore(),
                    m.hasCustomModelData() ? (Integer) m.getCustomModelData() : null, dye);
        }

        /** Giyilen esya bu parca mi. */
        boolean accepts(Look worn) {
            return type == worn.type
                    && java.util.Objects.equals(name, worn.name)
                    && java.util.Objects.equals(model, worn.model)
                    && java.util.Objects.equals(dye, worn.dye)
                    && (!colored || worn.colored)
                    && (!lore || worn.lore);
        }
    }

    private final String id;
    private String name;
    private final List<ItemStack> pieces = new ArrayList<>();
    private final List<Look> looks = new ArrayList<>();
    /** Bu surumde okunamayan parcalar: dosyadan silinmesin. */
    final List<String> unreadable = new ArrayList<>();

    GearSet(String id, String name) {
        this.id = id;
        this.name = name;
    }

    public String getId() {
        return id;
    }

    /** Renk kodlariyla (&) ad. */
    public String getName() {
        return name;
    }

    void setName(String name) {
        this.name = name;
    }

    public String getDisplayName() {
        return Msg.color(name) + ChatColor.RESET;
    }

    public String getPlainName() {
        return ChatColor.stripColor(Msg.color(name)).trim();
    }

    public List<ItemStack> getPieces() {
        return Collections.unmodifiableList(pieces);
    }

    void add(ItemStack item) {
        ItemStack one = item.clone();
        one.setAmount(1);
        pieces.add(one);
        looks.add(Look.of(one));
    }

    void remove(int index) {
        pieces.remove(index);
        looks.remove(index);
    }

    boolean contains(Look worn) {
        for (Look l : looks) {
            if (l.accepts(worn)) return true;
        }
        return false;
    }
}
