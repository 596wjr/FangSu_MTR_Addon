package com.fangsu.escalator;

import com.fangsu.Main;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public final class EscalatorGuardCollision {
    private static final Map<Level, Index> WORLDS = new WeakHashMap<>();

    private static final class Guard {
        Map<BlockPos, VoxelShape> shapes = Map.of();
    }

    private static final class Index {
        final Map<UUID, Guard> guards = new HashMap<>();
        final Long2ObjectOpenHashMap<Long2ObjectOpenHashMap<Map<Guard, VoxelShape>>> chunks = new Long2ObjectOpenHashMap<>();
    }

    private EscalatorGuardCollision() { }

    public static void prepare(Level level, EscalatorDefinition definition, EscalatorGeometry.Path path, Executor gameThread) {
        if (!definition.settings().style().treadOnly()) return;
        var id = definition.id();
        Guard guard;
        synchronized (WORLDS) {
            Index index = WORLDS.computeIfAbsent(level, unused -> new Index());
            if (index.guards.containsKey(id)) return;
            guard = new Guard();
            index.guards.put(id, guard);
        }
        CompletableFuture.supplyAsync(() -> {
            var resolved = path != null ? path : EscalatorGeometry.plan(definition);
            Map<BlockPos, VoxelShape> shapes = new HashMap<>();
            EscalatorCollision.guards(definition.settings().style(), resolved).forEach((pos, cell) ->
                    shapes.put(pos, cell.shape().move(pos.getX(), pos.getY(), pos.getZ())));
            return shapes;
        }, Util.backgroundExecutor()).whenCompleteAsync((shapes, error) -> {
            synchronized (WORLDS) {
                Index index = WORLDS.get(level);
                if (index == null || index.guards.get(id) != guard) return;
                if (error == null) {
                    guard.shapes = shapes;
                    shapes.forEach((pos, shape) -> index.chunks
                            .computeIfAbsent(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4), unused -> new Long2ObjectOpenHashMap<>())
                            .computeIfAbsent(pos.asLong(), unused -> new HashMap<>()).put(guard, shape));
                } else {
                    Main.LOGGER.warn("[FangSu] Could not build escalator handrail collision {}", id, error);
                }
            }
        }, gameThread);
    }

    public static void remove(Level level, UUID id) {
        synchronized (WORLDS) {
            Index index = WORLDS.get(level);
            if (index == null) return;
            Guard guard = index.guards.remove(id);
            if (guard == null) return;
            for (BlockPos pos : guard.shapes.keySet()) {
                long chunk = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                var cells = index.chunks.get(chunk);
                var shapes = cells.get(pos.asLong());
                shapes.remove(guard);
                if (shapes.isEmpty()) cells.remove(pos.asLong());
                if (cells.isEmpty()) index.chunks.remove(chunk);
            }
            if (index.guards.isEmpty()) WORLDS.remove(level);
        }
    }

    public static void clear(Level level) {
        synchronized (WORLDS) {
            WORLDS.remove(level);
        }
    }

    public static List<VoxelShape> append(Level level, AABB bounds, List<VoxelShape> vanilla) {
        synchronized (WORLDS) {
            Index index = WORLDS.get(level);
            if (index == null || index.chunks.isEmpty()) return vanilla;
            ArrayList<VoxelShape> collisions = null;
            int minX = Mth.floor(bounds.minX), maxX = Mth.floor(bounds.maxX);
            int minY = Mth.floor(bounds.minY), maxY = Mth.floor(bounds.maxY);
            int minZ = Mth.floor(bounds.minZ), maxZ = Mth.floor(bounds.maxZ);
            for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
                for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                    var cells = index.chunks.get(ChunkPos.asLong(cx, cz));
                    if (cells == null || !level.hasChunk(cx, cz)) continue;
                    for (int x = Math.max(minX, cx << 4); x <= Math.min(maxX, (cx << 4) + 15); x++) {
                        for (int z = Math.max(minZ, cz << 4); z <= Math.min(maxZ, (cz << 4) + 15); z++) {
                            for (int y = minY; y <= maxY; y++) {
                                var shapes = cells.get(BlockPos.asLong(x, y, z));
                                if (shapes == null) continue;
                                if (collisions == null) collisions = new ArrayList<>(vanilla);
                                collisions.addAll(shapes.values());
                            }
                        }
                    }
                }
            }
            return collisions == null ? vanilla : collisions;
        }
    }
}
