package com.fangsu.escalator;

import com.fangsu.blockEntities.BlockEntityEscalatorPart;
import com.fangsu.client.ClientHooks;
import com.fangsu.mappings.ComponentHelper;
import com.fangsu.items.ItemEscalatorConnector;
import dev.architectury.event.events.common.PlayerEvent;
import dev.architectury.networking.NetworkManager;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class EscalatorPackets {
    private static final ResourceLocation REQUEST = new ResourceLocation("fangsu", "escalator_request");
    private static final ResourceLocation RESULT = new ResourceLocation("fangsu", "escalator_result");
    private static final int MAX_BYTES = 24 * 1024;
    private static final Map<UUID, EscalatorManager.Plan> PREVIEWS = new HashMap<>();
    private static final Map<UUID, Long> PREVIEW_TICKS = new HashMap<>();

    private static final Map<UUID, EscalatorManager.Planning> PENDING = new HashMap<>();
    private static final ThreadPoolExecutor PLANNING = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8), task -> {
                Thread worker = new Thread(task, "FangSu escalator planning");
                worker.setDaemon(true);
                return worker;
            });

    static { PLANNING.allowCoreThreadTimeOut(true); }

    private EscalatorPackets() { }

    public static void registerServer() {
        NetworkManager.registerReceiver(NetworkManager.Side.C2S, REQUEST, (buffer, context) -> {
            if (!(context.getPlayer() instanceof ServerPlayer player) || buffer.readableBytes() > MAX_BYTES) return;
            CompoundTag request;
            try {
                request = buffer.readNbt();
            } catch (RuntimeException ignored) {
                return;
            }
            if (request != null) context.queue(() -> handle(player, request));
        });
        PlayerEvent.PLAYER_QUIT.register(player -> {
            PENDING.remove(player.getUUID());
            PREVIEWS.remove(player.getUUID());
            PREVIEW_TICKS.remove(player.getUUID());
        });
    }

    public static void registerClient() {
        NetworkManager.registerReceiver(NetworkManager.Side.S2C, RESULT, (buffer, context) -> {
            CompoundTag result = buffer.readNbt();
            if (result != null) context.queue(() -> ClientHooks.ESCALATOR_PACKET.accept(result));
        });
    }

    public static void request(String operation, CompoundTag request) {
        request.putString("op", operation);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        buffer.writeNbt(request);
        NetworkManager.sendToServer(REQUEST, buffer);
    }

    static void requestPartAction(String operation, Level level, BlockPos pos) {
        CompoundTag request = new CompoundTag();
        request.putString("dimension", level.dimension().location().toString());
        request.putLong("pos", pos.asLong());
        request(operation, request);
    }

    private static ServerLevel level(ServerPlayer player) {
        return (ServerLevel) player.getCommandSenderWorld();
    }

    public static void openBuild(ServerPlayer player) {
        try {
            var nodes = EscalatorManager.nodes(player);
            CompoundTag result = packet("open_build");
            result.putLongArray("nodes", nodes.stream().mapToLong(BlockPos::asLong).toArray());
            var preset = ItemEscalatorConnector.preset(player.getMainHandItem());
            if (preset != null) result.put("preset", preset.write());
            send(player, result);
        } catch (IllegalArgumentException error) {
            tell(player, reason(error));
        }
    }

    public static void quickInstall(ServerPlayer player) {
        try {
            beginPlanning(player);
            var preset = ItemEscalatorConnector.preset(player.getMainHandItem());
            if (preset == null) preset = EscalatorStyleJson.quickDefault();
            var planning = EscalatorManager.prepare(player, BlockPos.ZERO, null, preset);
            planAsync(player, planning, plan -> {
                EscalatorManager.confirm(player, plan);
                send(player, packet("applied"));
                player.displayClientMessage(ComponentHelper.translatable("ui.fangsu.escalator.applied"), true);
            }, error -> tell(player, reason(error)));
        } catch (IllegalArgumentException error) {
            tell(player, reason(error));
        }
    }

    public static void openEdit(ServerPlayer player, BlockPos pos, UUID id) {
        try {
            var entry = EscalatorManager.editTarget(player, pos, id);
            CompoundTag result = packet("open_edit");
            result.putLong("pos", pos.asLong());
            result.put("definition", entry.definition().write());
            send(player, result);
        } catch (IllegalArgumentException error) {
            tell(player, reason(error));
        }
    }

    private static void handle(ServerPlayer player, CompoundTag request) {
        ServerLevel level = level(player);
        if (!level.dimension().location().toString().equals(request.getString("dimension"))) return;
        String op = request.getString("op");
        try {
            switch (op) {
                case "preview" -> {
                    if (!request.hasUUID("request")) return;
                    planAsync(player, prepare(player, request), plan -> preview(player, request, plan),
                            error -> replyError(player, request, error));
                }
                case "place" -> {
                    if (!player.isCreative()) throw new IllegalArgumentException("stale");
                    planAsync(player, prepare(player, request), plan -> {
                        EscalatorManager.confirm(player, plan);
                        send(player, packet("applied"));
                    }, error -> replyError(player, request, error));
                }
                case "confirm" -> {
                    if (!request.hasUUID("token")) return;
                    EscalatorManager.Plan plan = PREVIEWS.remove(player.getUUID());
                    if (plan == null || !plan.token().equals(request.getUUID("token"))) {
                        throw new IllegalArgumentException("stale");
                    }
                    EscalatorManager.confirm(player, plan);
                    send(player, packet("applied"));
                }
                case "definition" -> definition(player, request);
                case "dismantle" -> {
                    if (request.contains("pos", Tag.TAG_LONG)) {
                        EscalatorManager.dismantleAt(player, BlockPos.of(request.getLong("pos")));
                    }
                }
                case "remove_fill" -> {
                    BlockPos pos = BlockPos.of(request.getLong("pos"));
                    if (EscalatorManager.close(player, pos, 8) && level.hasChunkAt(pos)
                            && level.getBlockEntity(pos) instanceof BlockEntityEscalatorPart part
                            && com.fangsu.blocks.BlockEscalatorPart.targetsFinish(player, part)) {
                        com.fangsu.blocks.BlockEscalatorPart.removeFinish(player, part);
                    }
                }
                case "motion" -> {
                    UUID id = request.getUUID("id");
                    BlockPos pos = BlockPos.of(request.getLong("pos"));
                    int revision = request.getInt("revision");
                    EscalatorManager.editMotion(player, pos, id, revision,
                            EscalatorDefinition.Motion.valueOf(request.getString("motion")),
                            request.contains("speed", net.minecraft.nbt.Tag.TAG_ANY_NUMERIC) ? request.getDouble("speed") : null);
                    send(player, packet("applied"));
                }
            }
        } catch (RuntimeException error) {
            if (op.equals("definition")) return;
            replyError(player, request, error);
        }
    }

    private static void replyError(ServerPlayer player, CompoundTag request, RuntimeException error) {
        CompoundTag reply = packet("error");
        if (request.hasUUID("request")) reply.putUUID("request", request.getUUID("request"));
        reply.putString("reason", reason(error));
        send(player, reply);
    }

    private static void planAsync(ServerPlayer player, EscalatorManager.Planning planning,
                                  Consumer<EscalatorManager.Plan> complete, Consumer<RuntimeException> failed) {
        UUID id = player.getUUID();
        var server = planning.level().getServer();
        if (PENDING.putIfAbsent(id, planning) != null) throw new IllegalArgumentException("busy");
        try {
            PLANNING.execute(() -> {
                EscalatorManager.Plan result;
                try {
                    result = planning.solve();
                } catch (RuntimeException error) {
                    server.execute(() -> {
                        if (finishPlanning(id, player, planning)) failed.accept(error);
                    });
                    return;
                }
                server.execute(() -> {
                    if (!finishPlanning(id, player, planning)) return;
                    try {
                        complete.accept(result);
                    } catch (RuntimeException error) {
                        failed.accept(error);
                    }
                });
            });
        } catch (RejectedExecutionException busy) {
            PENDING.remove(id);
            throw new IllegalArgumentException("busy");
        }
    }

    private static boolean finishPlanning(UUID id, ServerPlayer player, EscalatorManager.Planning planning) {
        return PENDING.remove(id, planning) && level(player) == planning.level()
                && planning.level().getServer().getPlayerList().getPlayer(id) == player;
    }

    private static void beginPlanning(ServerPlayer player) {
        long tick = level(player).getGameTime();
        UUID playerId = player.getUUID();
        if (PENDING.containsKey(playerId)) throw new IllegalArgumentException("busy");
        Long previous = PREVIEW_TICKS.get(playerId);
        if (previous != null && tick >= previous && tick - previous < 10) throw new IllegalArgumentException("busy");
        PREVIEW_TICKS.put(playerId, tick);
        PREVIEWS.remove(playerId);
    }

    private static EscalatorManager.Planning prepare(ServerPlayer player, CompoundTag request) {
        beginPlanning(player);
        UUID id = request.hasUUID("id") ? request.getUUID("id") : null;
        var settings = EscalatorDefinition.Settings.read(request.getCompound("settings"));
        var plan = EscalatorManager.prepare(player, BlockPos.of(request.getLong("pos")), id, settings);
        if (id != null && request.getInt("revision") != plan.previous().definition().revision()) {
            throw new IllegalArgumentException("stale");
        }
        return plan;
    }

    private static void preview(ServerPlayer player, CompoundTag request, EscalatorManager.Plan plan) {
        UUID playerId = player.getUUID();
        var settings = plan.definition().settings();
        var placement = EscalatorManager.placement(player, plan);
        CompoundTag reply = packet("preview");
        reply.putUUID("request", request.getUUID("request"));
        reply.putDouble("angle", plan.path().slopeDegrees());
        reply.putInt("cells", plan.cells().size());
        if (placement.conflicts() == 0 || player.isCreative()) {
            PREVIEWS.put(playerId, plan);
            reply.putUUID("token", plan.token());
        }
        double half = settings.style().width() / 2;
        double length = plan.path().length();
        int samples = Math.max(2, Math.min(64, (int) Math.ceil(length * 2)));
        ListTag dots = new ListTag();
        for (int i = 0; i <= samples; i++) {
            var frame = plan.path().sample(i * length / samples);
            for (double x : new double[]{-half, 0, half}) {
                dots.add(point(frame.center().add(frame.right().scale(x)).add(0, 0.05, 0)));
            }
        }
        reply.put("dots", dots);
        reply.putInt("conflictCount", placement.conflicts());
        reply.putInt("displaced", placement.displaced().size());
        reply.putLongArray("conflicts", placement.highlights().stream().mapToLong(BlockPos::asLong).toArray());
        send(player, reply);
    }

    private static CompoundTag point(Vec3 point) {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("x", point.x);
        tag.putDouble("y", point.y);
        tag.putDouble("z", point.z);
        return tag;
    }

    private static void definition(ServerPlayer player, CompoundTag request) {
        if (!request.hasUUID("id")) return;
        ServerLevel level = level(player);
        UUID id = request.getUUID("id");
        BlockPos pos = BlockPos.of(request.getLong("pos"));
        if (!EscalatorManager.close(player, pos, 528) || !level.hasChunkAt(pos)
                || !(level.getBlockEntity(pos) instanceof BlockEntityEscalatorPart part)
                || !part.members().containsKey(id)) return;
        var entry = EscalatorData.get(level).entry(id);
        if (entry == null) {
            EscalatorManager.reconcile(level, part);
            return;
        }
        send(player, snapshot(entry.definition()));
    }

    static void publish(ServerLevel level, EscalatorDefinition definition) {
        CompoundTag result = snapshot(definition);
        for (ServerPlayer player : level.players()) send(player, result);
    }

    static void removed(ServerLevel level, UUID id) {
        CompoundTag result = packet("removed");
        result.putUUID("id", id);
        for (ServerPlayer player : level.players()) send(player, result);
    }

    private static CompoundTag snapshot(EscalatorDefinition definition) {
        CompoundTag result = packet("definition");
        result.put("definition", definition.write());
        return result;
    }

    private static CompoundTag packet(String operation) {
        CompoundTag tag = new CompoundTag();
        tag.putString("op", operation);
        return tag;
    }

    private static void send(ServerPlayer player, CompoundTag payload) {
        payload.putString("dimension", level(player).dimension().location().toString());
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        buffer.writeNbt(payload);
        NetworkManager.sendToPlayer(player, RESULT, buffer);
    }

    private static void tell(ServerPlayer player, String reason) {
        player.displayClientMessage(ComponentHelper.translatable("ui.fangsu.escalator.error." + reason), true);
    }

    private static String reason(RuntimeException error) {
        String reason = error.getMessage();
        return reason != null && switch (reason) {
            case "nodes", "reach", "unavailable", "space", "curve", "steep", "volume", "stale",
                    "blocked", "placement", "tool", "busy" -> true;
            default -> false;
        } ? reason : "settings";
    }
}
