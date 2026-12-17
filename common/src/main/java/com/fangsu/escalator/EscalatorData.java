package com.fangsu.escalator;

import com.fangsu.Main;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class EscalatorData extends SavedData {
    public static final class Entry {
        private final EscalatorDefinition definition;
        private final Set<Long> cells;
        private EscalatorGeometry.Path path;

        Entry(EscalatorDefinition definition, Set<Long> cells, EscalatorGeometry.Path path) {
            this.definition = definition;
            this.cells = Set.copyOf(cells);
            this.path = path;
        }

        public EscalatorDefinition definition() { return definition; }
        Set<Long> cells() { return cells; }

        public EscalatorGeometry.Path path() {
            if (path == null) path = EscalatorGeometry.plan(definition);
            return path;
        }
    }

    private final Map<UUID, Entry> entries = new HashMap<>();

    public static EscalatorData get(ServerLevel level) {
        //#if MC_VERSION >= 12002
        //$$ return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(EscalatorData::new, EscalatorData::load, null), "fangsu_escalators");
        //#else
        return level.getDataStorage().computeIfAbsent(EscalatorData::load, EscalatorData::new, "fangsu_escalators");
        //#endif
    }

    public Entry entry(UUID id) { return entries.get(id); }

    void put(EscalatorDefinition definition, Set<Long> cells, EscalatorGeometry.Path path) {
        entries.put(definition.id(), new Entry(definition, cells, path));
        setDirty();
    }

    void remove(UUID id) {
        if (entries.remove(id) != null) setDirty();
    }

    @Override public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Entry entry : entries.values()) {
            CompoundTag definition = entry.definition().write();
            definition.putLongArray("cells", entry.cells().stream().mapToLong(Long::longValue).toArray());
            list.add(definition);
        }
        tag.put("instances", list);
        return tag;
    }

    private static EscalatorData load(CompoundTag tag) {
        EscalatorData data = new EscalatorData();
        ListTag list = tag.getList("instances", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag saved = list.getCompound(i);
            try {
                var definition = EscalatorDefinition.read(saved);
                long[] positions = saved.getLongArray("cells");
                if (positions.length > EscalatorCollision.CELL_LIMIT) throw new IllegalArgumentException("cell count");
                Set<Long> cells = new HashSet<>();
                for (long pos : positions) cells.add(pos);
                data.entries.put(definition.id(), new Entry(definition, cells, null));
            } catch (RuntimeException error) {
                Main.LOGGER.warn("[FangSu] Invalid saved escalator", error);
            }
        }
        return data;
    }
}
