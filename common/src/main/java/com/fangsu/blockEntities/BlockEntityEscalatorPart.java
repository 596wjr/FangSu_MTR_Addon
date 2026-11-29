package com.fangsu.blockEntities;

import com.fangsu.Main;
import com.fangsu.blocks.ModBlocks;
import com.fangsu.client.ClientHooks;
import com.fangsu.escalator.EscalatorCollision;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class BlockEntityEscalatorPart extends BlockEntity {
    public static final int MAX_OWNERS = 4;
    public record Member(int revision, EscalatorCollision.Cell cell) { }

    private Map<UUID, Member> members = Map.of();
    private Map<UUID, VoxelShape> individual = Map.of();
    private VoxelShape shape = Shapes.empty();

    public BlockEntityEscalatorPart(BlockPos pos, BlockState state) {
        super(ModBlocks.BLOCK_ENTITY_ESCALATOR_PART.get(), pos, state);
    }

    public Map<UUID, Member> members() { return members; }
    public VoxelShape shape() { return shape; }

    public UUID hit(Vec3 from, Vec3 to) {
        UUID id = null;
        double best = Double.POSITIVE_INFINITY;
        for (var entry : individual.entrySet()) {
            BlockHitResult hit = entry.getValue().clip(from, to, worldPosition);
            if (hit == null) continue;
            double distance = hit.getLocation().distanceToSqr(from);
            if (distance < best || distance == best && id != null && entry.getKey().compareTo(id) < 0) {
                best = distance;
                id = entry.getKey();
            }
        }
        return id;
    }

    public void collectSupports(AABB footprint, Set<UUID> result) {
        AABB local = footprint.move(-worldPosition.getX(), -worldPosition.getY(), -worldPosition.getZ());
        for (var entry : individual.entrySet()) {
            if (result.contains(entry.getKey())) continue;
            for (var box : entry.getValue().toAabbs()) {
                if (EscalatorCollision.supportsFootprint(local, box)) {
                    result.add(entry.getKey());
                    break;
                }
            }
        }
    }

    public void configure(Map<UUID, Member> updated) {
        replace(updated);
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    private void replace(Map<UUID, Member> updated) {
        members = Map.copyOf(updated);
        Map<UUID, VoxelShape> shapes = new HashMap<>();
        members.forEach((id, data) -> shapes.put(id, EscalatorCollision.Cell.combine(List.of(data.cell()))));
        individual = Map.copyOf(shapes);
        shape = EscalatorCollision.Cell.combine(members.values().stream().map(Member::cell).toList());
        notifyClient();
    }

    @Override public void setLevel(Level level) {
        super.setLevel(level);
        if (level instanceof net.minecraft.server.level.ServerLevel server) {
            com.fangsu.escalator.EscalatorManager.partLoaded(server, worldPosition);
        }
        notifyClient();
    }

    @Override public void setRemoved() {
        super.setRemoved();
        notifyClient();
    }

    private void notifyClient() {
        if (level != null && level.isClientSide) ClientHooks.ESCALATOR_CELL_CHANGED.accept(this);
    }

    @Override protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        saveCell(tag);
    }

    @Override public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        saveCell(tag);
        return tag;
    }

    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    private void saveCell(CompoundTag tag) {
        ListTag cells = new ListTag();
        members.forEach((id, member) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("id", id);
            entry.putInt("revision", member.revision());
            entry.putLongArray("shape", member.cell().write());
            cells.add(entry);
        });
        tag.put("escalators", cells);
    }

    @Override public void load(CompoundTag tag) {
        super.load(tag);
        Map<UUID, Member> loaded = new HashMap<>();
        ListTag cells = tag.getList("escalators", Tag.TAG_COMPOUND);
        if (cells.size() <= MAX_OWNERS) {
            for (int i = 0; i < cells.size(); i++) {
                CompoundTag entry = cells.getCompound(i);
                try {
                    loaded.put(entry.getUUID("id"), new Member(entry.getInt("revision"),
                            EscalatorCollision.Cell.read(entry.getLongArray("shape"))));
                } catch (RuntimeException error) {
                    Main.LOGGER.warn("[FangSu] Invalid escalator part at {}", worldPosition, error);
                }
            }
        }
        replace(loaded);
    }
}
