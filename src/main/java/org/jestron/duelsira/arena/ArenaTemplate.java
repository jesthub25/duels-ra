package org.jestron.duelsira.arena;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockState;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Arenanin "olmasi gereken" hali, bellekte sikistirilmis: blok basina 2 bayt (palet indeksi) + NBT'li bloklar.
 * WorldEdit panosu bundan uretildikten sonra bellekte tutulmaz.
 * Indeks sirasi: ((y - minY) * sizeZ + (z - minZ)) * sizeX + (x - minX)
 */
final class ArenaTemplate {

    /** Bir arenada olabilecek en fazla blok (~40 MB sablon). */
    static final long MAX_VOLUME = 20_000_000L;

    private final int sizeX, sizeZ;
    private final char[] indices;
    private final BlockState[] states;
    private final Map<Integer, BaseBlock> nbt;
    // palet (ana thread'de doldurulur)
    private Material[] types;
    private BlockData[] data;
    /** Tek hali olan bloklar (tas, hava...): tur karsilastirmasi yeter, nesne olusturulmaz. */
    private boolean[] simple;

    private ArenaTemplate(int sizeX, int sizeZ, char[] indices, BlockState[] states, Map<Integer, BaseBlock> nbt) {
        this.sizeX = sizeX;
        this.sizeZ = sizeZ;
        this.indices = indices;
        this.states = states;
        this.nbt = nbt;
    }

    /** Panodan sablon uretir. Arka plan thread'inde calisabilir. */
    static ArenaTemplate of(Arena a, Clipboard clip) {
        BlockVector3 min = clip.getRegion().getMinimumPoint();
        BlockVector3 size = clip.getRegion().getMaximumPoint().subtract(min).add(1, 1, 1);
        int sx = a.getSizeX(), sy = a.getSizeY(), sz = a.getSizeZ();
        if (size.getBlockX() != sx || size.getBlockY() != sy || size.getBlockZ() != sz) {
            throw new IllegalStateException("schem boyutu arena ile uyusmuyor");
        }
        if (a.getVolume() > MAX_VOLUME) {
            throw new IllegalStateException("arena cok buyuk (" + a.getVolume() + " blok)");
        }
        char[] idx = new char[(int) a.getVolume()];
        Map<BlockState, Integer> ids = new HashMap<>();
        List<BlockState> states = new ArrayList<>();
        Map<Integer, BaseBlock> nbt = new HashMap<>();
        int i = 0;
        for (int y = 0; y < sy; y++) {
            for (int z = 0; z < sz; z++) {
                for (int x = 0; x < sx; x++, i++) {
                    BaseBlock full = clip.getFullBlock(min.add(x, y, z));
                    BlockState s = full.toImmutableState();
                    Integer id = ids.get(s);
                    if (id == null) {
                        id = states.size();
                        if (id > Character.MAX_VALUE) throw new IllegalStateException("cok fazla farkli blok");
                        ids.put(s, id);
                        states.add(s);
                    }
                    idx[i] = (char) id.intValue();
                    if (full.hasNbtData()) nbt.put(i, full);
                }
            }
        }
        return new ArenaTemplate(sx, sz, idx, states.toArray(new BlockState[0]), nbt);
    }

    /** Paleti Bukkit karsiligina cevirir. Ana thread. */
    void bind() {
        types = new Material[states.length];
        data = new BlockData[states.length];
        simple = new boolean[states.length];
        for (int p = 0; p < states.length; p++) {
            data[p] = BukkitAdapter.adapt(states[p]);
            types[p] = data[p].getMaterial();
            simple[p] = data[p].getAsString().indexOf('[') < 0;
        }
    }

    int paletteSize() {
        return states.length;
    }

    boolean hasNbt(int index) {
        return nbt.containsKey(index);
    }

    Iterable<Integer> nbtIndices() {
        return nbt.keySet();
    }

    /** @return NBT'li ise tam blok, degilse null */
    BaseBlock full(int index) {
        return nbt.get(index);
    }

    BlockState state(int index) {
        return states[indices[index]];
    }

    /** Bir chunk'ta sablondan farkli bloklarin indeksleri. Arka plan thread'inde calisabilir. */
    void diff(Arena a, ChunkSnapshot snap, int cx, int cz, IntList out) {
        int minX = a.getMinX(), minY = a.getMinY(), minZ = a.getMinZ();
        int x0 = Math.max(minX, cx << 4), x1 = Math.min(a.getMaxX(), (cx << 4) + 15);
        int z0 = Math.max(minZ, cz << 4), z1 = Math.min(a.getMaxZ(), (cz << 4) + 15);
        for (int y = minY; y <= a.getMaxY(); y++) {
            for (int z = z0; z <= z1; z++) {
                int i = ((y - minY) * sizeZ + (z - minZ)) * sizeX + (x0 - minX);
                for (int x = x0; x <= x1; x++, i++) {
                    int p = indices[i];
                    boolean same = snap.getBlockType(x & 15, y, z & 15) == types[p]
                            && (simple[p] || data[p].equals(snap.getBlockData(x & 15, y, z & 15)));
                    if (!same) out.add(i);
                }
            }
        }
    }

    /** Kutulama yapmayan basit int listesi. */
    static final class IntList {
        private int[] values = new int[64];
        private int size;

        void add(int v) {
            if (size == values.length) values = Arrays.copyOf(values, size * 2);
            values[size++] = v;
        }

        int get(int i) {
            return values[i];
        }

        int size() {
            return size;
        }
    }
}
