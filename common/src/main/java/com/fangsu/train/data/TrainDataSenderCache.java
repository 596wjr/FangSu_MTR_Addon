package com.fangsu.train.data;

import com.fangsu.Main;
import com.fangsu.blockEntities.BlockEntityTrainDataSender;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.HashMap;
import java.util.Objects;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;

final class TrainDataSenderCache extends SavedData {
    private static final String NAME = "fangsu_train_data_senders";
    private static final String SENDER_ID = Main.MOD_ID + ":train_data_sender";

    private final Map<Long, Map<BlockPos, TrainDataSenderConfig>> indexedChunks = new HashMap<>();
    private final Map<Long, Integer> retryAfter = new HashMap<>();

    static TrainDataSenderCache get(ServerLevel level) {
        //#if MC_VERSION >= 12002
        //$ return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(TrainDataSenderCache::new,
        //$         TrainDataSenderCache::load, net.minecraft.util.datafix.DataFixTypes.LEVEL), NAME);
        //#else
        return level.getDataStorage().computeIfAbsent(TrainDataSenderCache::load, TrainDataSenderCache::new, NAME);
        //#endif
    }

    void forEachAlong(ServerLevel level, Vec3 from, Vec3 to, int radius,
                      BiConsumer<BlockPos, TrainDataSenderConfig> consumer) {
        int minX = ((int) Math.floor(Math.min(from.x, to.x)) - radius) >> 4;
        int maxX = ((int) Math.floor(Math.max(from.x, to.x)) + radius) >> 4;
        int minZ = ((int) Math.floor(Math.min(from.z, to.z)) - radius) >> 4;
        int maxZ = ((int) Math.floor(Math.max(from.z, to.z)) + radius) >> 4;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                Map<BlockPos, TrainDataSenderConfig> candidates = sendersIn(level, x, z);
                if (candidates != null) candidates.forEach(consumer);
            }
        }
    }

    private Map<BlockPos, TrainDataSenderConfig> sendersIn(ServerLevel level, int x, int z) {
        long key = ChunkPos.asLong(x, z);
        Map<BlockPos, TrainDataSenderConfig> senders = indexedChunks.get(key);
        if (senders != null) return senders;

        int tick = level.getServer().getTickCount();
        Integer retry = retryAfter.get(key);
        if (retry != null && tick - retry < 0) return null;
        try {
            senders = readSenders(level, new ChunkPos(x, z));
        } catch (IOException | CompletionException exception) {
            retryAfter.put(key, tick + 200);
            Main.LOGGER.warn("Failed to read train data senders in {} chunk {}, {}",
                    level.dimension().location(), x, z, exception);
            return null;
        }
        retryAfter.remove(key);
        indexedChunks.put(key, senders);
        setDirty();
        return senders;
    }

    void update(ServerLevel level, BlockPos pos, TrainDataSenderConfig config) {
        int x = pos.getX() >> 4;
        int z = pos.getZ() >> 4;
        retryAfter.remove(ChunkPos.asLong(x, z));
        Map<BlockPos, TrainDataSenderConfig> senders = sendersIn(level, x, z);
        if (senders == null) return;
        if (config.entries().isEmpty()) {
            if (senders.remove(pos) != null) setDirty();
        } else if (!Objects.equals(senders.put(pos.immutable(), config), config)) {
            setDirty();
        }
    }

    void remove(BlockPos pos) {
        Map<BlockPos, TrainDataSenderConfig> senders = indexedChunks.get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        if (senders != null && senders.remove(pos) != null) setDirty();
    }

    private static TrainDataSenderCache load(CompoundTag tag) {
        TrainDataSenderCache cache = new TrainDataSenderCache();
        for (long chunk : tag.getLongArray("indexed_chunks")) {
            cache.indexedChunks.put(chunk, new HashMap<>());
        }
        for (Tag item : tag.getList("senders", Tag.TAG_COMPOUND)) {
            CompoundTag sender = (CompoundTag) item;
            BlockPos pos = BlockPos.of(sender.getLong("pos"));
            TrainDataSenderConfig config = TrainDataSenderConfig.read(sender.getCompound("config"));
            if (!config.entries().isEmpty()) {
                long chunk = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                cache.indexedChunks.computeIfAbsent(chunk, ignored -> new HashMap<>()).put(pos, config);
            }
        }
        return cache;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putLongArray("indexed_chunks", indexedChunks.keySet().stream().mapToLong(Long::longValue).toArray());
        ListTag senders = new ListTag();
        indexedChunks.values().forEach(chunk -> chunk.forEach((pos, config) -> {
            CompoundTag sender = new CompoundTag();
            sender.putLong("pos", pos.asLong());
            sender.put("config", config.write());
            senders.add(sender);
        }));
        tag.put("senders", senders);
        return tag;
    }

    private static Map<BlockPos, TrainDataSenderConfig> readSenders(ServerLevel level, ChunkPos position) throws IOException {
        Map<BlockPos, TrainDataSenderConfig> senders = new HashMap<>();
        LevelChunk chunk = level.getChunkSource().getChunkNow(position.x, position.z);
        if (chunk != null) {
            for (BlockPos pos : chunk.getBlockEntitiesPos()) {
                var entity = chunk.getBlockEntities().get(pos);
                if (entity instanceof BlockEntityTrainDataSender sender) {
                    if (!sender.config().entries().isEmpty()) senders.put(pos.immutable(), sender.config());
                } else if (entity == null) {
                    readSender(chunk.getBlockEntityNbt(pos), position, senders);
                }
            }
            return senders;
        }

        // 旧存档首次经过这段轨道时，补录存档中的发送器配置，无需加载或生成区块。
        CompoundTag tag = readStoredChunk(level, position);
        if (tag != null) {
            CompoundTag data = tag.contains("Level", Tag.TAG_COMPOUND) ? tag.getCompound("Level") : tag;
            String key = data.contains("block_entities", Tag.TAG_LIST) ? "block_entities" : "TileEntities";
            for (Tag entity : data.getList(key, Tag.TAG_COMPOUND)) {
                readSender((CompoundTag) entity, position, senders);
            }
        }
        return senders;
    }

    private static CompoundTag readStoredChunk(ServerLevel level, ChunkPos position) throws IOException {
        //#if MC_VERSION >= 11900
        return level.getChunkSource().chunkMap.read(position).join().orElse(null);
        //#else
        //$$ return level.getChunkSource().chunkMap.read(position);
        //#endif
    }

    private static void readSender(CompoundTag tag, ChunkPos chunk, Map<BlockPos, TrainDataSenderConfig> senders) {
        if (tag == null || !SENDER_ID.equals(tag.getString("id"))) return;
        int x = tag.getInt("x");
        int z = tag.getInt("z");
        if ((x >> 4) != chunk.x || (z >> 4) != chunk.z) return;
        TrainDataSenderConfig config = TrainDataSenderConfig.read(tag.getCompound("config"));
        if (!config.entries().isEmpty()) senders.put(new BlockPos(x, tag.getInt("y"), z), config);
    }
}
