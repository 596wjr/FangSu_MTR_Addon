package com.fangsu.escalator.client;

import com.fangsu.Main;
import com.fangsu.blockEntities.BlockEntityEscalatorPart;
import com.fangsu.client.ClientHooks;
import com.fangsu.escalator.EscalatorDefinition;
import com.fangsu.escalator.EscalatorGeometry;
import com.fangsu.escalator.EscalatorGuardCollision;
import com.fangsu.escalator.EscalatorManager;
import com.fangsu.escalator.EscalatorPackets;
import dev.architectury.event.events.client.ClientTickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class EscalatorClient {
    record Visible(EscalatorDefinition definition, EscalatorGeometry.Path path,
                   Map<Long, Integer> chunks, int references) { }

    private static final class Instance {
        final Map<BlockPos, Integer> cells = new HashMap<>();
        final Map<Long, Integer> chunks = new HashMap<>();
        EscalatorDefinition definition;
        EscalatorGeometry.Path path;
        long nextRequest;
        int minimumRevision;
    }

    private static ClientLevel world;
    private static final Map<BlockPos, Map<UUID, BlockEntityEscalatorPart.Member>> MEMBERS = new HashMap<>();
    private static final Map<UUID, Instance> INSTANCES = new HashMap<>();
    private static EscalatorScreen draft;
    private static UUID cameraRide;
    private static double cameraResidual;
    private static float previousCameraOffset, cameraOffset;

    private EscalatorClient() { }

    public static void init() {
        ClientHooks.ESCALATOR_CELL_CHANGED = EscalatorClient::cellChanged;
        ClientHooks.ESCALATOR_PACKET = EscalatorClient::receive;
        ClientTickEvent.CLIENT_POST.register(EscalatorClient::tick);
    }

    public static void reload(ResourceManager manager) {
        EscalatorRenderer.clear();
        EscalatorStyleRegistry.reload(manager);
        EscalatorFinishRenderer.reload();
    }

    private static void checkWorld(ClientLevel next) {
        if (world == next) return;
        if (world != null) EscalatorGuardCollision.clear(world);
        world = next;
        MEMBERS.clear();
        INSTANCES.clear();
        EscalatorFinishRenderer.newWorld();
        draft = null;
        cameraRide = null;
        previousCameraOffset = cameraOffset = 0;
        EscalatorRenderer.clear();
    }

    private static void cellChanged(BlockEntityEscalatorPart part) {
        if (!(part.getLevel() instanceof ClientLevel level) || level != Minecraft.getInstance().level) return;
        checkWorld(level);
        EscalatorFinishRenderer.update(part);
        BlockPos pos = part.getBlockPos();
        var before = MEMBERS.getOrDefault(pos, Map.of());
        var after = part.isRemoved() ? Map.<UUID, BlockEntityEscalatorPart.Member>of() : part.members();
        long chunk = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        for (UUID id : before.keySet()) {
            if (after.containsKey(id)) continue;
            Instance instance = INSTANCES.get(id);
            if (instance == null) continue;
            instance.cells.remove(pos);
            instance.chunks.computeIfPresent(chunk, (key, count) -> count <= 1 ? null : count - 1);
            if (instance.cells.isEmpty()) {
                INSTANCES.remove(id);
                EscalatorGuardCollision.remove(level, id);
                EscalatorRenderer.remove(id);
            }
        }
        for (var entry : after.entrySet()) {
            Instance instance = INSTANCES.computeIfAbsent(entry.getKey(), unused -> new Instance());
            Integer existing = instance.cells.put(pos, entry.getValue().revision());
            if (existing == null) instance.chunks.merge(chunk, 1, Integer::sum);
            instance.minimumRevision = Math.max(instance.minimumRevision, entry.getValue().revision());
        }
        if (after.isEmpty()) MEMBERS.remove(pos);
        else MEMBERS.put(pos, after);
    }

    private static void receive(CompoundTag message) {
        var client = Minecraft.getInstance();
        checkWorld(client.level);
        if (world == null || !world.dimension().location().toString().equals(message.getString("dimension"))) return;
        switch (message.getString("op")) {
            case "definition" -> loadDefinition(message.getCompound("definition"));
            case "removed" -> {
                UUID id = message.getUUID("id");
                INSTANCES.remove(id);
                EscalatorGuardCollision.remove(world, id);
                EscalatorRenderer.remove(id);
            }
            case "open_build" -> {
                long[] nodes = message.getLongArray("nodes");
                if (nodes.length != 2) return;
                if (draft == null || !draft.matchesBuild(nodes)) {
                    var preset = message.contains("preset", Tag.TAG_COMPOUND)
                            ? EscalatorDefinition.Settings.read(message.getCompound("preset")) : null;
                    draft = new EscalatorScreen(nodes, preset);
                }
                client.setScreen(draft);
            }
            case "open_edit" -> {
                EscalatorDefinition definition = loadDefinition(message.getCompound("definition"));
                if (definition == null) return;
                BlockPos pos = BlockPos.of(message.getLong("pos"));
                if (draft == null || !draft.matchesEdit(pos, definition)) draft = new EscalatorScreen(pos, definition);
                client.setScreen(draft);
            }
            case "applied" -> {
                if (draft != null) draft.applied();
                draft = null;
            }
            default -> {
                if (draft != null) draft.response(message);
            }
        }
    }

    private static EscalatorDefinition loadDefinition(CompoundTag value) {
        try {
            EscalatorDefinition definition = EscalatorDefinition.read(value);
            Instance instance = INSTANCES.get(definition.id());
            if (instance == null) return definition;
            if (instance.definition == null || instance.definition.revision() <= definition.revision()) {
                var previous = instance.definition;
                instance.definition = definition;
                if (previous == null || !sameGeometry(previous, definition)) {
                    instance.path = null;
                    var clientLevel = world;
                    EscalatorGuardCollision.remove(clientLevel, definition.id());
                    EscalatorRenderer.remove(definition.id());
                    CompletableFuture.supplyAsync(() -> EscalatorGeometry.plan(definition), net.minecraft.Util.backgroundExecutor())
                            .whenComplete((path, error) -> Minecraft.getInstance().execute(() -> {
                                if (world != clientLevel || INSTANCES.get(definition.id()) != instance
                                        || !sameGeometry(instance.definition, definition)) return;
                                if (error == null) {
                                    instance.path = path;
                                    EscalatorGuardCollision.prepare(clientLevel, definition, path, Minecraft.getInstance());
                                } else Main.LOGGER.warn("[FangSu] Could not solve synchronized escalator {}", definition.id(), error);
                            }));
                } else if ((previous.settings().motion().sign == 0) != (definition.settings().motion().sign == 0)) {
                    EscalatorRenderer.remove(definition.id());
                }
            }
            return definition;
        } catch (RuntimeException error) {
            Main.LOGGER.warn("[FangSu] Invalid synchronized escalator", error);
            return null;
        }
    }

    private static boolean sameGeometry(EscalatorDefinition a, EscalatorDefinition b) {
        return a.start().equals(b.start()) && a.end().equals(b.end())
                && a.settings().style().equals(b.settings().style()) && a.settings().first() == b.settings().first()
                && a.settings().last() == b.settings().last();
    }

    private static void tick(Minecraft client) {
        checkWorld(client.level);
        if (world == null || client.player == null) return;
        long tick = world.getGameTime();
        int requests = 0;
        for (var entry : INSTANCES.entrySet()) {
            Instance instance = entry.getValue();
            if (requests >= 8 || instance.cells.isEmpty() || tick < instance.nextRequest
                    || instance.definition != null && instance.definition.revision() >= instance.minimumRevision) continue;
            BlockPos pos = instance.cells.keySet().iterator().next();
            CompoundTag request = new CompoundTag();
            request.putUUID("id", entry.getKey());
            request.putLong("pos", pos.asLong());
            send("definition", request);
            instance.nextRequest = tick + 40;
            requests++;
        }

        var ride = EscalatorManager.carry(client.player, id -> {
            Instance instance = INSTANCES.get(id);
            return instance == null || instance.definition == null || instance.path == null
                    || instance.definition.revision() < instance.minimumRevision
                    ? null : new EscalatorManager.Ride(instance.definition, instance.path);
        });
        updateCamera(ride, client.player.getY());

        if (draft != null && tick % 4 == 0) {
            for (Vec3 dot : draft.dots()) {
                world.addParticle(ParticleTypes.END_ROD, dot.x, dot.y, dot.z, 0, 0, 0);
            }
            for (BlockPos pos : draft.conflicts()) {
                world.addParticle(ParticleTypes.ANGRY_VILLAGER, pos.getX() + 0.5, pos.getY() + 0.9, pos.getZ() + 0.5, 0, 0, 0);
            }
        }
    }

    private static void updateCamera(EscalatorManager.RideHeight ride, double actualHeight) {
        previousCameraOffset = cameraOffset;
        if (ride == null) {
            cameraRide = null;
            cameraOffset *= 0.5F;
            if (Math.abs(cameraOffset) < 0.001F) cameraOffset = 0;
            return;
        }
        double residual = actualHeight - ride.surface();
        if (!ride.id().equals(cameraRide)) {
            cameraRide = ride.id();
            cameraResidual = residual;
        }
        // 只平滑碰撞台阶带来的视点偏差，保留原版实体碰撞。
        cameraResidual += (residual - cameraResidual) * 0.22;
        cameraOffset = (float) net.minecraft.util.Mth.clamp(cameraResidual - residual, -0.16, 0.16);
    }

    public static float cameraOffset(float partialTick) {
        return net.minecraft.util.Mth.lerp(partialTick, previousCameraOffset, cameraOffset);
    }

    static List<Visible> visible() {
        List<Visible> result = new ArrayList<>();
        for (Instance instance : INSTANCES.values()) {
            if (instance.definition != null && instance.path != null && !instance.cells.isEmpty()
                    && instance.definition.revision() >= instance.minimumRevision) {
                result.add(new Visible(instance.definition, instance.path, instance.chunks, instance.cells.size()));
            }
        }
        return result;
    }

    static void send(String operation, CompoundTag request) {
        if (world == null) return;
        request.putString("dimension", world.dimension().location().toString());
        EscalatorPackets.request(operation, request);
    }

    static List<Vec3> dots(CompoundTag tag) {
        List<Vec3> dots = new ArrayList<>();
        var encoded = tag.getList("dots", Tag.TAG_COMPOUND);
        for (int i = 0; i < encoded.size(); i++) {
            var point = encoded.getCompound(i);
            dots.add(new Vec3(point.getDouble("x"), point.getDouble("y"), point.getDouble("z")));
        }
        return List.copyOf(dots);
    }
}
