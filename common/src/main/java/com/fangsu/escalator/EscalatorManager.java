package com.fangsu.escalator;

import com.fangsu.Main;
import com.fangsu.blockEntities.BlockEntityEscalatorPart;
import com.fangsu.blockEntities.BlockEntityEscalatorPart.Member;
import com.fangsu.blockEntities.BlockEntityEscalatorPart.Finish;
import com.fangsu.blocks.BlockEscalatorNode;
import com.fangsu.blocks.BlockEscalatorPart;
import com.fangsu.blocks.ModBlocks;
import com.fangsu.items.ItemEscalatorConnector;
import com.fangsu.items.ModItems;
import com.fangsu.mappings.ComponentHelper;
import com.fangsu.platform.PlatformBlockSnapshot;
import com.fangsu.platform.PlatformPlacementPolicy;
import dev.architectury.event.events.common.BlockEvent;
import dev.architectury.event.events.common.TickEvent;
import dev.architectury.event.events.common.InteractionEvent;
import dev.architectury.event.EventResult;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class EscalatorManager {
    private static final Map<ServerLevel, Set<UUID>> REMOVED = new WeakHashMap<>();
    private static final ConcurrentLinkedQueue<LoadedCell> LOADED = new ConcurrentLinkedQueue<>();
    private static volatile boolean changing;

    private record LoadedCell(ServerLevel level, BlockPos pos, long until) { }

    record Planning(ServerLevel level, long tick, BlockPos target, EscalatorData.Entry previous,
                    EscalatorDefinition definition) {
        Plan solve() {
            var path = EscalatorGeometry.plan(definition);
            var cells = EscalatorCollision.build(definition.settings().style(), path);
            if (cells.isEmpty()) throw new IllegalArgumentException("volume");
            cells.values().forEach(EscalatorCollision.Cell::shape);
            return new Plan(level, UUID.randomUUID(), tick + 1200, target, previous, definition, path, cells);
        }
    }

    record Plan(ServerLevel level, UUID token, long expiry, BlockPos target,
                EscalatorData.Entry previous, EscalatorDefinition definition,
                EscalatorGeometry.Path path, Map<BlockPos, EscalatorCollision.Cell> cells) { }

    record Placement(Set<BlockPos> occupied, List<BlockPos> highlights, Set<UUID> displaced, int conflicts) { }
    private record Snapshot(BlockState state, Map<UUID, Member> members, Finish finish, CompoundTag original) { }
    public record Ride(EscalatorDefinition definition, EscalatorGeometry.Path path) { }
    public record RideHeight(UUID id, double surface) { }

    private EscalatorManager() { }

    public static void init() {
        InteractionEvent.LEFT_CLICK_BLOCK.register((player, hand, pos, face) -> {
            if (hand != InteractionHand.MAIN_HAND || player.isSpectator()) return EventResult.pass();
            var level = player.getCommandSenderWorld();
            if (!level.getBlockState(pos).is(ModBlocks.BLOCK_ESCALATOR_PART.get())) return EventResult.pass();
            if (!(level.getBlockEntity(pos) instanceof BlockEntityEscalatorPart part)
                    || !BlockEscalatorPart.targetsFinish(player, part)) return EventResult.interruptFalse();
            if (level.isClientSide) {
                CompoundTag request = new CompoundTag();
                request.putString("dimension", level.dimension().location().toString());
                request.putLong("pos", pos.asLong());
                EscalatorPackets.request("remove_fill", request);
            } else if (player instanceof ServerPlayer actor) {
                BlockEscalatorPart.removeFinish(actor, part);
            }
            return EventResult.interruptFalse();
        });
        InteractionEvent.RIGHT_CLICK_BLOCK.register((player, hand, pos, face) -> {
            if (hand != InteractionHand.MAIN_HAND || !player.isShiftKeyDown() || player.isSpectator()) {
                return EventResult.pass();
            }
            var level = player.getCommandSenderWorld();
            if (!level.getBlockState(pos).is(ModBlocks.BLOCK_ESCALATOR_PART.get())) return EventResult.pass();
            if (player instanceof ServerPlayer actor && level instanceof ServerLevel server
                    && level.getBlockEntity(pos) instanceof BlockEntityEscalatorPart part && !part.members().isEmpty()) {
                dismantle(server, pos, actor, part);
            }
            return EventResult.interruptTrue();
        });
        BlockEvent.BREAK.register((level, pos, state, player, xp) ->
                state.is(ModBlocks.BLOCK_ESCALATOR_PART.get()) ? EventResult.interruptFalse() : EventResult.pass());
        TickEvent.SERVER_POST.register(server -> {
            int size = Math.min(LOADED.size(), 1024);
            for (int i = 0; i < size; i++) {
                LoadedCell loaded = LOADED.poll();
                if (loaded == null) break;
                if (loaded.level().getServer() != server || loaded.until() < loaded.level().getGameTime()) continue;
                if (loaded.level().getChunkSource().getChunkNow(loaded.pos().getX() >> 4, loaded.pos().getZ() >> 4) == null) {
                    LOADED.add(loaded);
                    continue;
                }
                if (loaded.level().getBlockEntity(loaded.pos()) instanceof BlockEntityEscalatorPart part) {
                    reconcile(loaded.level(), part);
                }
            }
            for (ServerLevel level : server.getAllLevels()) {
                Set<UUID> missing = REMOVED.remove(level);
                if (missing != null) {
                    for (UUID id : missing) {
                        try {
                            removeDamaged(level, id);
                        } catch (IllegalArgumentException error) {
                            Main.LOGGER.warn("[FangSu] Could not clear damaged escalator {}", id, error);
                        }
                    }
                }
            }
        });
    }

    static Planning prepare(ServerPlayer player, BlockPos target, UUID group, EscalatorDefinition.Settings settings) {
        ServerLevel level = (ServerLevel) player.getCommandSenderWorld();
        EscalatorData.Entry previous = null;
        EscalatorDefinition definition;
        if (group == null) {
            List<BlockPos> selected = nodes(player);
            var start = nodeEndpoint(level, selected.get(0), settings.style(), true);
            var end = nodeEndpoint(level, selected.get(1), settings.style(), false);
            definition = new EscalatorDefinition(UUID.randomUUID(), 1, start, end, settings, level.getGameTime(), 0);
        } else {
            previous = editTarget(player, target, group);
            var old = previous.definition().withSettings(settings, level.getGameTime());
            var start = resolveFloor(level, old.start(), settings.style(), true);
            var end = resolveFloor(level, old.end(), settings.style(), false);
            definition = new EscalatorDefinition(old.id(), old.revision(), start, end, settings, old.phaseTick(), old.phaseOffset());
        }
        return new Planning(level, level.getGameTime(), target, previous, definition);
    }

    private static EscalatorDefinition.Endpoint nodeEndpoint(ServerLevel level, BlockPos pos, EscalatorDefinition.Style style, boolean start) {
        return resolveFloor(level, BlockEscalatorNode.endpoint(level.getBlockState(pos), pos), style, start);
    }

    private static EscalatorDefinition.Endpoint resolveFloor(ServerLevel level, EscalatorDefinition.Endpoint endpoint,
                                                            EscalatorDefinition.Style style, boolean start) {
        if (!style.hasStationFloor()) return endpoint;
        BlockPos pos = endpoint.pos();
        Vec3 inward = endpoint.direction();
        Vec3 right = new Vec3(inward.z, 0, -inward.x).scale(start ? style.offset() : -style.offset());
        double edge = 0.65 / Math.max(Math.abs(inward.x), Math.abs(inward.z));
        Vec3 approach = Vec3.atCenterOf(pos).add(right).subtract(inward.scale(edge));
        double top = floorAt(level, approach.x, pos.getY() - 1, approach.z);
        if (top == 0) top = floorAt(level, pos.getX() + 0.5, pos.getY() - 1, pos.getZ() + 0.5);
        double offset = top > 0 ? top - 1 : endpoint.groundOffset();
        return new EscalatorDefinition.Endpoint(pos, endpoint.rotation(), offset, true);
    }

    private static double floorAt(ServerLevel level, double x, int y, double z) {
        BlockPos pos = new BlockPos(Mth.floor(x), y, Mth.floor(z));
        if (!level.hasChunkAt(pos)) return 0;
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.is(ModBlocks.BLOCK_ESCALATOR_PART.get())) return 0;
        double localX = x - pos.getX(), localZ = z - pos.getZ();
        double top = 0;
        for (AABB box : state.getCollisionShape(level, pos).toAabbs()) {
            if (box.maxY <= 1 && localX >= box.minX && localX <= box.maxX && localZ >= box.minZ && localZ <= box.maxZ) {
                top = Math.max(top, box.maxY);
            }
        }
        return top;
    }

    static Placement placement(ServerPlayer player, Plan plan) {
        ServerLevel level = plan.level();
        UUID owner = plan.definition().id();
        Set<BlockPos> reusingNodes = plan.previous() == null ? Set.of(plan.definition().start().pos(), plan.definition().end().pos()) : Set.of();
        Set<BlockPos> occupied = touched(plan);
        Set<UUID> displaced = new HashSet<>();
        List<BlockPos> highlights = new ArrayList<>();
        int conflicts = 0;
        for (BlockPos pos : occupied) {
            if (!PlatformPlacementPolicy.accessible(level, player, pos)) throw new IllegalArgumentException("unavailable");
            EscalatorCollision.Cell proposed = plan.cells().get(pos);
            if (proposed == null) continue;
            Map<UUID, Member> members = members(level, pos);
            boolean overlaps = false;
            int ownersAfterPlacement = 1;
            for (var member : members.entrySet()) {
                if (member.getKey().equals(owner)) continue;
                if (proposed.intersects(member.getValue().cell())) {
                    overlaps = true;
                    displaced.add(member.getKey());
                } else ownersAfterPlacement++;
            }
            if (ownersAfterPlacement > BlockEntityEscalatorPart.MAX_OWNERS) throw new IllegalArgumentException("volume");
            if (overlaps || members.isEmpty() && !level.getBlockState(pos).isAir() && !reusingNodes.contains(pos)) {
                conflicts++;
                if (highlights.size() < 24) highlights.add(pos);
            }
        }
        if (player.isCreative()) {
            // 整台移走重叠的扶梯。相邻且不相交的共享格成员仍保留。
            for (UUID id : displaced) {
                var old = EscalatorData.get(level).entry(id);
                if (old == null) continue;
                for (long packed : old.cells()) {
                    BlockPos pos = BlockPos.of(packed);
                    if (!PlatformPlacementPolicy.accessible(level, player, pos)) throw new IllegalArgumentException("unavailable");
                    occupied.add(pos);
                }
            }
            if (occupied.size() > EscalatorCollision.CELL_LIMIT * 2) throw new IllegalArgumentException("volume");
        } else displaced.clear();
        return new Placement(occupied, List.copyOf(highlights), Set.copyOf(displaced), conflicts);
    }

    static void confirm(ServerPlayer player, Plan plan) {
        ServerLevel level = (ServerLevel) player.getCommandSenderWorld();
        if (plan.level() != level || plan.expiry() < level.getGameTime()) throw new IllegalArgumentException("stale");
        var definition = plan.definition();
        if (plan.previous() == null) {
            List<BlockPos> selected = nodes(player);
            if (!selected.equals(List.of(definition.start().pos(), definition.end().pos()))
                    || !nodeEndpoint(level, selected.get(0), definition.settings().style(), true).equals(definition.start())
                    || !nodeEndpoint(level, selected.get(1), definition.settings().style(), false).equals(definition.end())) {
                throw new IllegalArgumentException("stale");
            }
        } else if (editTarget(player, plan.target(), definition.id()) != plan.previous()) {
            throw new IllegalArgumentException("stale");
        }
        Placement placement = placement(player, plan);
        if (placement.conflicts() > 0 && !player.isCreative()) throw new IllegalArgumentException("blocked");

        final EscalatorDefinition committed = plan.previous() == null
                ? new EscalatorDefinition(definition.id(), 1, definition.start(), definition.end(),
                        definition.settings(), level.getGameTime(), 0)
                : new EscalatorDefinition(definition.id(), definition.revision(), definition.start(), definition.end(),
                        definition.settings(), level.getGameTime(), plan.previous().definition().phase(level.getGameTime()));
        Set<BlockPos> consume = plan.previous() == null ? Set.of(definition.start().pos(), definition.end().pos()) : Set.of();
        mutate(level, placement.occupied(), committed.id(), plan.cells(), committed.revision(),
                committed.settings().style().treadOnly(), consume, placement.displaced());
        for (UUID id : placement.displaced()) {
            EscalatorData.get(level).remove(id);
            EscalatorGuardCollision.remove(level, id);
            EscalatorPackets.removed(level, id);
        }
        Set<Long> cells = new HashSet<>();
        for (BlockPos pos : plan.cells().keySet()) cells.add(pos.asLong());
        EscalatorData.get(level).put(committed, cells, plan.path());
        EscalatorGuardCollision.remove(level, committed.id());
        EscalatorGuardCollision.prepare(level, committed, plan.path(), level.getServer());
        if (plan.previous() == null) {
            ItemEscalatorConnector.remember(player.getMainHandItem(), committed.settings());
            ItemEscalatorConnector.clear(player.getMainHandItem());
        }
        EscalatorPackets.publish(level, committed);
    }

    private static void dismantle(ServerLevel level, BlockPos pos, ServerPlayer player, BlockEntityEscalatorPart part) {
        UUID owner = part.members().size() > 1
                ? BlockEscalatorPart.targetOwner(player, part) : part.members().keySet().iterator().next();
        try {
            if (owner == null) throw new IllegalArgumentException("reach");
            var entry = target(player, pos, owner, false);
            Set<BlockPos> cells = new HashSet<>();
            for (long packed : entry.cells()) {
                BlockPos cell = BlockPos.of(packed);
                if (!PlatformPlacementPolicy.accessible(level, player, cell)) throw new IllegalArgumentException("unavailable");
                cells.add(cell);
            }
            BlockState state = level.getBlockState(pos);
            remove(level, owner, entry, cells);
            level.levelEvent(null, 2001, pos, Block.getId(state));
        } catch (IllegalArgumentException error) {
            player.displayClientMessage(ComponentHelper.translatable("ui.fangsu.escalator.error." + error.getMessage()), true);
        }
    }

    private static void remove(ServerLevel level, UUID owner, EscalatorData.Entry entry, Set<BlockPos> cells) {
        mutate(level, cells, owner, Map.of(), entry.definition().revision(), false, Set.of(), Set.of());
        EscalatorData.get(level).remove(owner);
        EscalatorGuardCollision.remove(level, owner);
        EscalatorPackets.removed(level, owner);
    }

    public static void brush(ServerPlayer player, BlockPos pos, UUID owner) {
        try {
            var entry = target(player, pos, owner, false);
            var motion = entry.definition().settings().motion().next();
            setMotion(player, entry, motion, entry.definition().settings().speed());
            player.displayClientMessage(ComponentHelper.translatable("ui.fangsu.escalator.motion." + motion.name().toLowerCase(java.util.Locale.ROOT)), true);
        } catch (IllegalArgumentException error) {
            player.displayClientMessage(ComponentHelper.translatable("ui.fangsu.escalator.error." + error.getMessage()), true);
        }
    }

    static void editMotion(ServerPlayer player, BlockPos pos, UUID owner, int revision,
                           EscalatorDefinition.Motion motion, Double speed) {
        var entry = editTarget(player, pos, owner);
        if (entry.definition().revision() != revision) throw new IllegalArgumentException("stale");
        setMotion(player, entry, motion, speed == null ? entry.definition().settings().speed() : speed);
    }

    private static void setMotion(ServerPlayer player, EscalatorData.Entry entry, EscalatorDefinition.Motion motion, double speed) {
        ServerLevel level = (ServerLevel) player.getCommandSenderWorld();
        var settings = entry.definition().settings();
        if (settings.motion() == motion && settings.speed() == speed) return;
        var changed = entry.definition().withSettings(
                new EscalatorDefinition.Settings(settings.style(), settings.first(), settings.last(), motion, speed), level.getGameTime());
        EscalatorData.get(level).put(changed, entry.cells(), entry.path());
        EscalatorPackets.publish(level, changed);
    }

    static List<BlockPos> nodes(ServerPlayer player) {
        ServerLevel level = (ServerLevel) player.getCommandSenderWorld();
        List<BlockPos> nodes = ItemEscalatorConnector.selected(level, player.getMainHandItem());
        if (nodes.size() != 2 || nodes.get(0).equals(nodes.get(1))) throw new IllegalArgumentException("nodes");
        if (!close(player, nodes.get(0), 8) && !close(player, nodes.get(1), 8)) throw new IllegalArgumentException("reach");
        for (BlockPos pos : nodes) {
            if (!PlatformPlacementPolicy.accessible(level, player, pos)) throw new IllegalArgumentException("unavailable");
            if (!(level.getBlockState(pos).getBlock() instanceof BlockEscalatorNode)) throw new IllegalArgumentException("nodes");
        }
        return nodes;
    }

    static EscalatorData.Entry editTarget(ServerPlayer player, BlockPos pos, UUID owner) {
        return target(player, pos, owner, true);
    }

    private static EscalatorData.Entry target(ServerPlayer player, BlockPos pos, UUID owner, boolean wrench) {
        ServerLevel level = (ServerLevel) player.getCommandSenderWorld();
        if (wrench && !player.getMainHandItem().is(ModItems.ITEM_WRENCH.get())) throw new IllegalArgumentException("tool");
        if (!close(player, pos, 8) || !PlatformPlacementPolicy.accessible(level, player, pos)) throw new IllegalArgumentException("reach");
        if (!members(level, pos).containsKey(owner)) throw new IllegalArgumentException("stale");
        var entry = EscalatorData.get(level).entry(owner);
        if (entry == null || !entry.cells().contains(pos.asLong())) throw new IllegalArgumentException("stale");
        return entry;
    }

    static boolean close(ServerPlayer player, BlockPos pos, double range) {
        return player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= range * range;
    }

    public static boolean isHousing(ServerLevel level, UUID owner, Vec3 hit) {
        var entry = EscalatorData.get(level).entry(owner);
        if (entry == null) return false;
        var path = entry.path();
        var frame = path.sample(path.closestHorizontal(hit));
        return hit.y < frame.center().y - 0.10;
    }

    private static Set<BlockPos> touched(Plan plan) {
        Set<BlockPos> touched = new HashSet<>(plan.cells().keySet());
        if (plan.previous() != null) {
            for (long packed : plan.previous().cells()) touched.add(BlockPos.of(packed));
        } else {
            touched.add(plan.definition().start().pos());
            touched.add(plan.definition().end().pos());
        }
        return touched;
    }

    private static Map<UUID, Member> members(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof BlockEntityEscalatorPart part ? part.members() : Map.of();
    }

    private static void mutate(ServerLevel level, Set<BlockPos> occupied, UUID owner,
                               Map<BlockPos, EscalatorCollision.Cell> newCells, int revision, boolean treadOnly,
                               Set<BlockPos> consume, Set<UUID> displaced) {
        Map<BlockPos, Snapshot> saved = new LinkedHashMap<>();
        changing = true;
        try {
            for (BlockPos pos : occupied) {
                BlockState state = level.getBlockState(pos);
                Map<UUID, Member> before = members(level, pos);
                boolean part = state.is(ModBlocks.BLOCK_ESCALATOR_PART.get());
                CompoundTag original = part ? null : PlatformBlockSnapshot.capture(level, pos);
                Finish finish = level.getBlockEntity(pos) instanceof BlockEntityEscalatorPart cell ? cell.finish() : null;
                saved.put(pos, new Snapshot(state, before, finish, original));
                Map<UUID, Member> after = new HashMap<>(before);
                after.remove(owner);
                displaced.forEach(after::remove);
                var cell = newCells.get(pos);
                if (cell != null) after.put(owner, new Member(revision, cell, treadOnly));
                if (!after.isEmpty()) {
                    // 原方块实体已保存；覆盖容器时避免在回滚前生成掉落物。
                    if (!part && level.getBlockEntity(pos) != null) level.removeBlockEntity(pos);
                    writeCell(level, pos, after, finish);
                } else if (state.is(ModBlocks.BLOCK_ESCALATOR_PART.get()) || consume.contains(pos) && state.is(ModBlocks.BLOCK_ESCALATOR_NODE.get())) {
                    // An old lining in a released casing cell can now stand as an ordinary block.
                    var replacement = treadOnly && finish != null && finish.owner().equals(owner)
                            && level.isUnobstructed(null, net.minecraft.world.phys.shapes.Shapes.block().move(pos.getX(), pos.getY(), pos.getZ()))
                            ? finish.material() : Blocks.AIR.defaultBlockState();
                    if (!level.setBlock(pos, replacement, 3)) throw new IllegalStateException("could not clear escalator cell");
                }
            }
        } catch (RuntimeException error) {
            for (var entry : saved.entrySet()) {
                BlockPos pos = entry.getKey();
                Snapshot snapshot = entry.getValue();
                try {
                    if (snapshot.state().is(ModBlocks.BLOCK_ESCALATOR_PART.get())) {
                        writeCell(level, pos, snapshot.members(), snapshot.finish());
                    }
                    else if (!PlatformBlockSnapshot.restore(level, pos, snapshot.original())) {
                        throw new IllegalStateException("could not restore " + pos);
                    }
                } catch (RuntimeException restoreError) {
                    error.addSuppressed(restoreError);
                }
            }
            Main.LOGGER.error("[FangSu] Escalator placement rolled back", error);
            throw new IllegalArgumentException("placement");
        } finally {
            changing = false;
        }
    }

    private static void writeCell(ServerLevel level, BlockPos pos, Map<UUID, Member> data, Finish finish) {
        if (!level.getBlockState(pos).is(ModBlocks.BLOCK_ESCALATOR_PART.get())
                && !level.setBlock(pos, ModBlocks.BLOCK_ESCALATOR_PART.get().defaultBlockState(), 3)) {
            throw new IllegalStateException("could not set escalator cell");
        }
        if (!(level.getBlockEntity(pos) instanceof BlockEntityEscalatorPart cell)) {
            throw new IllegalStateException("missing escalator block entity");
        }
        cell.configure(data, finish);
    }

    public static void partRemoved(ServerLevel level, BlockEntityEscalatorPart part) {
        if (!changing && !part.members().isEmpty()) {
            REMOVED.computeIfAbsent(level, unused -> new HashSet<>()).addAll(part.members().keySet());
        }
    }

    private static void removeDamaged(ServerLevel level, UUID id) {
        EscalatorData data = EscalatorData.get(level);
        var entry = data.entry(id);
        if (entry == null) return;
        Set<BlockPos> loaded = new HashSet<>();
        for (long packed : entry.cells()) {
            var pos = BlockPos.of(packed);
            if (level.hasChunkAt(pos) && members(level, pos).containsKey(id)) loaded.add(pos);
        }
        remove(level, id, entry, loaded);
    }

    public static void partLoaded(ServerLevel level, BlockPos pos) {
        if (!changing) LOADED.add(new LoadedCell(level, pos.immutable(), level.getGameTime() + 200));
    }

    public static void reconcile(ServerLevel level, BlockEntityEscalatorPart part) {
        if (changing || part.isRemoved()) return;
        Map<UUID, Member> valid = new HashMap<>(part.members());
        EscalatorData data = EscalatorData.get(level);
        boolean changed = valid.keySet().removeIf(id -> {
            var entry = data.entry(id);
            if (entry == null || !entry.cells().contains(part.getBlockPos().asLong())) return true;
            EscalatorGuardCollision.prepare(level, entry.definition(), null, level.getServer());
            return false;
        });
        if (!changed) return;
        if (!valid.isEmpty()) part.configure(valid);
        else {
            changing = true;
            try {
                level.setBlock(part.getBlockPos(), Blocks.AIR.defaultBlockState(), 3);
            } finally {
                changing = false;
            }
        }
    }

    public static RideHeight carry(Player player, Function<UUID, Ride> lookup) {
        //#if MC_VERSION >= 12000
        boolean grounded = player.onGround();
        //#else
        //$$ boolean grounded = player.isOnGround();
        //#endif
        if (player.isSpectator() || player.isPassenger() || player.getAbilities().flying
                || !grounded && player.getDeltaMovement().y > 0.01) return null;

        Vec3 feet = player.position();
        AABB body = player.getBoundingBox();
        // 上坡时，玩家的前脚会先被较高的碰撞体支撑，不能只查中心点下方的格子。
        AABB footprint = new AABB(body.minX + 0.001, feet.y - 0.075, body.minZ + 0.001,
                body.maxX - 0.001, feet.y + 0.015, body.maxZ - 0.001);
        Level level = player.getCommandSenderWorld();
        Set<UUID> owners = new HashSet<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = Mth.floor(footprint.minX); x <= Mth.floor(footprint.maxX); x++) {
            for (int z = Mth.floor(footprint.minZ); z <= Mth.floor(footprint.maxZ); z++) {
                // 顶面恰好在整数高度时，碰撞盒属于下一格下方。
                for (int y = Mth.floor(footprint.minY - 0.0001); y <= Mth.floor(footprint.maxY); y++) {
                    pos.set(x, y, z);
                    if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof BlockEntityEscalatorPart cell) {
                        cell.collectSupports(footprint, owners);
                    }
                }
            }
        }

        Ride support = null;
        UUID owner = null;
        double d = 0;
        double distance = Double.POSITIVE_INFINITY;
        for (UUID id : owners) {
            Ride ride = lookup.apply(id);
            if (ride == null) continue;
            double at = ride.path().closestHorizontal(feet);
            var frame = ride.path().sample(at);
            Vec3 relative = feet.subtract(frame.center());
            var style = ride.definition().settings().style();
            if (!movingSurface(style, ride.path(), at)) continue;
            double maxSupportHeight = 0.19 + Math.hypot(body.getXsize(), body.getZsize()) / 2
                    * Math.tan(Math.toRadians(Math.abs(ride.path().slopeDegrees())));
            double walkableWidth = style.parts().get(EscalatorDefinition.Part.STEP).boxes().stream()
                    .filter(box -> box.maxY() == 0).mapToDouble(box -> Math.min(-box.minX(), box.maxX()))
                    .max().orElse(style.width() / 2);
            if (relative.y < -0.19 || relative.y > maxSupportHeight
                    || Math.abs(relative.dot(frame.right())) > walkableWidth) continue;
            double error = relative.lengthSqr();
            if (error < distance || error == distance && id.compareTo(owner) < 0) {
                support = ride;
                owner = id;
                distance = error;
                d = at;
            }
        }
        if (support == null) return null;
        var settings = support.definition().settings();
        if (settings.motion() == EscalatorDefinition.Motion.STOPPED) return null;
        var path = support.path();
        double next = d + settings.motion().sign * settings.speed() / 20;
        next = Mth.clamp(next, settings.style().firstEndLength(), path.length() - settings.style().lastEndLength());
        Vec3 step = support.path().sample(next).center().subtract(support.path().sample(d).center());
        if (step.horizontalDistanceSqr() > 1e-8) {
            // 向下探测接触面，保留原版踏步抬升和下坡贴地判定。
            double down = Math.min(-0.125, step.y - 0.125);
            player.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(step.x, down, step.z));
            if (player.position().distanceToSqr(feet) > 1e-8) {
                return new RideHeight(owner, path.sample(path.closestHorizontal(player.position())).center().y);
            }
        }
        return null;
    }

    static boolean movingSurface(EscalatorDefinition.Style style, EscalatorGeometry.Path path, double mileage) {
        return mileage > style.firstEndLength() + 1e-6 && mileage < path.length() - style.lastEndLength() - 1e-6;
    }
}
