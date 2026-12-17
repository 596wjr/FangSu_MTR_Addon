package com.fangsu.blockEntities;

import com.fangsu.Main;
import com.fangsu.blocks.ModBlocks;
import com.fangsu.client.ClientHooks;
import com.fangsu.escalator.EscalatorCollision;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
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
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class BlockEntityEscalatorPart extends BlockEntity {
    public static final int MAX_OWNERS = 4;
    public record Member(int revision, EscalatorCollision.Cell cell, boolean treadOnly) { }
    public record Finish(UUID owner, BlockState material, boolean paid) { }

    private Map<UUID, Member> members = Map.of();
    private VoxelShape shape = Shapes.empty();
    private VoxelShape finishShape = Shapes.empty();
    private Finish finish;

    public BlockEntityEscalatorPart(BlockPos pos, BlockState state) {
        super(ModBlocks.BLOCK_ENTITY_ESCALATOR_PART.get(), pos, state);
    }

    public Map<UUID, Member> members() { return members; }
    public VoxelShape shape() { return shape; }
    public Finish finish() { return finish; }
    public VoxelShape finishShape() { return finishShape; }

    public EscalatorCollision.Cell underside(UUID owner) {
        Member member = members.get(owner);
        return member == null || member.treadOnly() ? null
                : member.cell().underside(members.values().stream().map(Member::cell).toList());
    }

    public UUID hit(Vec3 from, Vec3 to) {
        UUID id = null;
        double best = Double.POSITIVE_INFINITY;
        for (var entry : members.entrySet()) {
            BlockHitResult hit = entry.getValue().cell().shape().clip(from, to, worldPosition);
            if (hit == null) continue;
            double distance = hit.getLocation().distanceToSqr(from);
            if (distance < best || distance == best && id != null && entry.getKey().compareTo(id) < 0) {
                best = distance;
                id = entry.getKey();
            }
        }
        return id;
    }

    public boolean hitsFinish(Vec3 from, Vec3 to) {
        if (finish == null) return false;
        BlockHitResult fillHit = finishShape.clip(from, to, worldPosition);
        if (fillHit == null) return false;
        BlockHitResult outlineHit = shape.clip(from, to, worldPosition);
        return outlineHit != null && fillHit.getLocation().distanceToSqr(outlineHit.getLocation()) < 1e-8;
    }

    public void collectSupports(AABB footprint, Set<UUID> result) {
        AABB local = footprint.move(-worldPosition.getX(), -worldPosition.getY(), -worldPosition.getZ());
        for (var entry : members.entrySet()) {
            if (result.contains(entry.getKey())) continue;
            for (var box : entry.getValue().cell().supportBoxes()) {
                if (EscalatorCollision.supportsFootprint(local, box)) {
                    result.add(entry.getKey());
                    break;
                }
            }
        }
    }

    public void configure(Map<UUID, Member> updated) {
        configure(updated, finish);
    }

    public void configure(Map<UUID, Member> updated, Finish updatedFinish) {
        replace(updated, updatedFinish);
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    private void replace(Map<UUID, Member> updated, Finish updatedFinish) {
        members = Map.copyOf(updated);
        var added = updatedFinish == null ? null : underside(updatedFinish.owner());
        finishShape = added == null ? Shapes.empty() : added.shape();
        finish = finishShape.isEmpty() ? null : updatedFinish;
        if (members.isEmpty()) {
            shape = Shapes.empty();
        } else if (members.size() == 1 && finish == null) {
            shape = members.values().iterator().next().cell().shape();
        } else {
            var collision = new java.util.ArrayList<EscalatorCollision.Cell>(members.size() + 1);
            for (Member member : members.values()) collision.add(member.cell());
            if (finish != null) collision.add(added);
            shape = EscalatorCollision.Cell.combine(collision);
        }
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
            if (member.treadOnly()) entry.putBoolean("treadOnly", true);
            member.cell().write(entry);
            cells.add(entry);
        });
        tag.put("escalators", cells);
        if (finish != null) {
            tag.putUUID("finishOwner", finish.owner());
            tag.put("finishMaterial", NbtUtils.writeBlockState(finish.material()));
            tag.putBoolean("finishPaid", finish.paid());
        }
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
                            EscalatorCollision.Cell.read(entry), entry.getBoolean("treadOnly")));
                } catch (RuntimeException error) {
                    Main.LOGGER.warn("[FangSu] Invalid escalator part at {}", worldPosition, error);
                }
            }
        }
        Finish loadedFinish = null;
        if (tag.hasUUID("finishOwner") && tag.contains("finishMaterial", Tag.TAG_COMPOUND)) {
            //#if MC_VERSION >= 11903
            BlockState material = NbtUtils.readBlockState(net.minecraft.core.registries.BuiltInRegistries.BLOCK.asLookup(),
                    tag.getCompound("finishMaterial"));
            //#else
            //$$ BlockState material = NbtUtils.readBlockState(tag.getCompound("finishMaterial"));
            //#endif
            if (!material.isAir()) loadedFinish = new Finish(tag.getUUID("finishOwner"), material, tag.getBoolean("finishPaid"));
        }
        replace(loaded, loadedFinish);
    }
}
