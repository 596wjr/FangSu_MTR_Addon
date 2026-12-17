package com.fangsu.escalator.client;

import com.fangsu.blockEntities.BlockEntityEscalatorPart;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

final class EscalatorFinishRenderer {
    private static final int GRID = 16;
    private static final float SIDE_INSET = 0.006F;
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final Map<BlockPos, Fill> FILLS = new HashMap<>();
    private static final Map<VoxelShape, List<Face>> SURFACES = new WeakHashMap<>();

    private record Face(Direction direction, int plane, int u0, int v0, int u1, int v1) { }
    private record Material(TextureAtlasSprite sprite, int tint) { }

    private static final class Fill {
        final VoxelShape shape;
        final BlockState state;
        final AABB bounds;
        Material[] materials;

        Fill(BlockPos pos, VoxelShape shape, BlockState state) {
            this.shape = shape;
            this.state = state;
            this.bounds = new AABB(pos);
        }
    }

    private EscalatorFinishRenderer() { }

    static void update(BlockEntityEscalatorPart part) {
        BlockPos pos = part.getBlockPos();
        var finish = part.finish();
        if (part.isRemoved() || finish == null) {
            FILLS.remove(pos);
            return;
        }
        Fill old = FILLS.get(pos);
        if (old == null || old.shape != part.finishShape() || old.state != finish.material()) {
            FILLS.put(pos, new Fill(pos, part.finishShape(), finish.material()));
        }
    }

    static void newWorld() {
        FILLS.clear();
        SURFACES.clear();
    }

    static void reload() { FILLS.values().forEach(fill -> fill.materials = null); }

    static void render(ClientLevel level, PoseStack poses, Vec3 camera, Frustum frustum, MultiBufferSource buffers) {
        if (FILLS.isEmpty()) return;
        var client = Minecraft.getInstance();
        for (var entry : FILLS.entrySet()) {
            var fill = entry.getValue();
            if (EscalatorRenderer.distanceToSqr(fill.bounds, camera) > 64 * 64 || frustum != null && !frustum.isVisible(fill.bounds)) continue;
            BlockPos pos = entry.getKey();
            if (fill.materials == null) fill.materials = new Material[DIRECTIONS.length];
            var model = client.getBlockRenderer().getBlockModel(fill.state);
            var mesh = SURFACES.computeIfAbsent(fill.shape, EscalatorFinishRenderer::surface);
            int light = LevelRenderer.getLightColor(level, pos);
            int overlay = net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
            VertexConsumer out = buffers.getBuffer(Sheets.cutoutBlockSheet());
            poses.pushPose();
            try {
                poses.translate(pos.getX() - camera.x, pos.getY() - camera.y, pos.getZ() - camera.z);
                for (Face face : mesh) {
                    Direction direction = face.direction();
                    Material material = fill.materials[direction.ordinal()];
                    if (material == null) {
                        long seed = fill.state.getSeed(pos);
                        //#if MC_VERSION >= 11900
                        var random = net.minecraft.util.RandomSource.create(seed);
                        //#else
                        //$$ var random = new java.util.Random(seed);
                        //#endif
                        var quads = model.getQuads(fill.state, direction, random);
                        if (quads.isEmpty()) {
                            random.setSeed(seed);
                            quads = model.getQuads(fill.state, null, random);
                        }
                        var quad = quads.stream().filter(candidate -> candidate.getDirection() == direction).findFirst().orElse(null);
                        int tint = quad == null || !quad.isTinted() ? 0xffffff : client.getBlockColors().getColor(
                                fill.state, level, pos, quad.getTintIndex());
                        material = new Material(quad == null ? model.getParticleIcon() : quad.getSprite(), tint);
                        fill.materials[direction.ordinal()] = material;
                    }
                    boolean reverse = direction == Direction.EAST || direction == Direction.UP || direction == Direction.NORTH;
                    vertex(out, poses.last(), face, material, face.u0(), face.v0(), light, overlay);
                    vertex(out, poses.last(), face, material, reverse ? face.u0() : face.u1(), reverse ? face.v1() : face.v0(), light, overlay);
                    vertex(out, poses.last(), face, material, face.u1(), face.v1(), light, overlay);
                    vertex(out, poses.last(), face, material, reverse ? face.u1() : face.u0(), reverse ? face.v0() : face.v1(), light, overlay);
                }
            } finally {
                poses.popPose();
            }
        }
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, Face face, Material material,
                               int u, int v, int light, int overlay) {
        Direction direction = face.direction();
        float a = face.plane() / (float) GRID, b = u / (float) GRID, c = v / (float) GRID;
        // The finish can meet an escalator side on the same plane. Recess its side only.
        if (direction.getAxis() != Direction.Axis.Y) a -= direction.getAxisDirection().getStep() * SIDE_INSET;
        float x = direction.getAxis() == Direction.Axis.X ? a : b;
        float y = direction.getAxis() == Direction.Axis.Y ? a : c;
        float z = switch (direction.getAxis()) {
            case X -> b;
            case Y -> c;
            case Z -> a;
        };
        int tint = material.tint();
        // 直接在图集端点之间插值，避免不同版本 getU/getV 的坐标范围差异。
        TextureAtlasSprite sprite = material.sprite();
        float textureU = direction == Direction.EAST || direction == Direction.NORTH ? 1 - b : b;
        float textureV = direction.getAxis() == Direction.Axis.Y ? c : 1 - c;
        out.vertex(pose.pose(), x, y, z).color((tint >> 16) & 255, (tint >> 8) & 255, tint & 255, 255)
                .uv(Mth.lerp(textureU, sprite.getU0(), sprite.getU1()), Mth.lerp(textureV, sprite.getV0(), sprite.getV1()))
                .overlayCoords(overlay).uv2(light)
                .normal(pose.normal(), direction.getStepX(), direction.getStepY(), direction.getStepZ()).endVertex();
    }

    private static List<Face> surface(VoxelShape shape) {
        boolean[][][] solid = new boolean[GRID][GRID][GRID];
        shape.forAllBoxes((x0, y0, z0, x1, y1, z1) -> {
            for (int x = index(x0); x < index(x1); x++) {
                for (int y = index(y0); y < index(y1); y++) {
                    Arrays.fill(solid[x][y], index(z0), index(z1), true);
                }
            }
        });
        List<Face> faces = new ArrayList<>();
        boolean[][] mask = new boolean[GRID][GRID];
        for (Direction direction : DIRECTIONS) {
            int step = direction.getAxisDirection().getStep();
            for (int plane = 0; plane < GRID; plane++) {
                for (int v = 0; v < GRID; v++) {
                    for (int u = 0; u < GRID; u++) {
                        mask[v][u] = occupied(solid, direction.getAxis(), plane, u, v)
                                && !occupied(solid, direction.getAxis(), plane + step, u, v);
                    }
                }
                rectangles(faces, direction, plane + (step > 0 ? 1 : 0), mask);
            }
        }
        return List.copyOf(faces);
    }

    private static void rectangles(List<Face> faces, Direction direction, int plane, boolean[][] mask) {
        for (int v = 0; v < GRID; v++) {
            for (int u = 0; u < GRID; u++) {
                if (!mask[v][u]) continue;
                int u1 = u + 1;
                int v1 = v + 1;
                while (u1 < GRID && mask[v][u1]) u1++;
                while (v1 < GRID && covered(mask[v1], u, u1)) v1++;
                for (int row = v; row < v1; row++) Arrays.fill(mask[row], u, u1, false);
                faces.add(new Face(direction, plane, u, v, u1, v1));
            }
        }
    }

    private static boolean covered(boolean[] row, int from, int to) {
        for (int i = from; i < to; i++) if (!row[i]) return false;
        return true;
    }

    private static int index(double coordinate) { return (int) Math.round(coordinate * GRID); }

    private static boolean occupied(boolean[][][] solid, Direction.Axis axis, int plane, int u, int v) {
        if (plane < 0 || plane >= GRID) return false;
        return switch (axis) {
            case X -> solid[plane][v][u];
            case Y -> solid[u][plane][v];
            case Z -> solid[u][v][plane];
        };
    }
}
