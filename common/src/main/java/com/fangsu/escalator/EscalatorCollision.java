package com.fangsu.escalator;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;

import static com.fangsu.escalator.EscalatorDefinition.Part;

public final class EscalatorCollision {
    private static final int GRID = 16;
    private static final int VOLUME = GRID * GRID * GRID;
    private static final double EPSILON = 1e-7;
    public static final int CELL_LIMIT = 4096;

    private EscalatorCollision() { }

    public static final class Cell {
        private final BitSet bits;

        private Cell(BitSet bits) { this.bits = bits; }

        public static Cell read(long[] data) {
            if (data.length > VOLUME / Long.SIZE) throw new IllegalArgumentException("escalator cell");
            return new Cell(BitSet.valueOf(data));
        }

        public long[] write() { return bits.toLongArray(); }
        public boolean intersects(Cell other) { return bits.intersects(other.bits); }

        public static VoxelShape combine(Iterable<Cell> cells) {
            BitSet union = new BitSet(VOLUME);
            for (Cell cell : cells) union.or(cell.bits);
            VoxelShape shape = Shapes.empty();
            // 按厚度、宽度和长度合并邻接小方体，限制碰撞查询的盒数量。
            for (int index = union.nextSetBit(0); index >= 0; index = union.nextSetBit(index)) {
                int x = index % GRID, z = index / GRID % GRID, y = index / (GRID * GRID);
                int x1 = x + 1, z1 = z + 1, y1 = y + 1;
                while (x1 < GRID && union.get(index(x1, y, z))) x1++;
                while (z1 < GRID && filled(union, x, x1, y, z1)) z1++;
                while (y1 < GRID && planeFilled(union, x, x1, y1, z, z1)) y1++;
                for (int dy = y; dy < y1; dy++) {
                    for (int dz = z; dz < z1; dz++) {
                        int row = index(x, dy, dz);
                        union.clear(row, row + x1 - x);
                    }
                }
                shape = Shapes.or(shape, Shapes.box(x / 16.0, y / 16.0, z / 16.0, x1 / 16.0, y1 / 16.0, z1 / 16.0));
            }
            return shape;
        }

        private static boolean filled(BitSet bits, int x, int x1, int y, int z) {
            int start = index(x, y, z);
            return bits.nextClearBit(start) >= start + x1 - x;
        }

        private static boolean planeFilled(BitSet bits, int x, int x1, int y, int z, int z1) {
            for (int dz = z; dz < z1; dz++) if (!filled(bits, x, x1, y, dz)) return false;
            return true;
        }
    }

    public static boolean supportsFootprint(AABB footprint, AABB collision) {
        return collision.maxY >= footprint.minY && collision.maxY <= footprint.maxY
                && footprint.maxX > collision.minX && footprint.minX < collision.maxX
                && footprint.maxZ > collision.minZ && footprint.minZ < collision.maxZ;
    }

    public static Map<BlockPos, Cell> build(EscalatorDefinition.Style style, EscalatorGeometry.Path path) {
        Raster raster = new Raster();
        for (var entry : style.parts().entrySet()) {
            Part part = entry.getKey();
            var module = entry.getValue();
            for (var box : module.boxes()) {
                if (part == Part.START || part == Part.END) {
                    double base = part == Part.START ? 0 : path.length();
                    if (style.integratedEnds()) raster.sample(path, base, path.length(), box, false);
                    else raster.fixed(path.sample(base), box);
                    continue;
                }
                double limit = path.length() - style.lastEndLength();
                for (double base = style.firstEndLength(); base < limit; base += module.length()) {
                    raster.sample(path, base, limit, box, part == Part.STEP);
                }
            }
        }
        Map<BlockPos, Cell> cells = new HashMap<>();
        raster.cells.forEach((pos, bits) -> cells.put(pos, new Cell(bits)));
        return Map.copyOf(cells);
    }

    private static int index(int x, int y, int z) { return (y * GRID + z) * GRID + x; }

    private static final class Raster {
        private final Map<BlockPos, BitSet> cells = new HashMap<>();
        private int work;

        void sample(EscalatorGeometry.Path path, double base, double limit, EscalatorDefinition.Box box, boolean tread) {
            double end = Math.min(limit, base + box.maxZ());
            for (double d = base + box.minZ(); d < end - EPSILON; d += 0.125) {
                sweep(path.sample(d), path.sample(Math.min(end, d + 0.125)), box, tread);
            }
        }

        void fixed(EscalatorGeometry.Frame frame, EscalatorDefinition.Box box) {
            for (double z = box.minZ(); z < box.maxZ() - EPSILON; z += 0.125) {
                Vec3 a = frame.center().add(frame.forward().scale(z));
                Vec3 b = frame.center().add(frame.forward().scale(Math.min(box.maxZ(), z + 0.125)));
                sweep(new EscalatorGeometry.Frame(a, frame.forward(), frame.right(), frame.up()),
                        new EscalatorGeometry.Frame(b, frame.forward(), frame.right(), frame.up()), box, false);
            }
        }

        void sweep(EscalatorGeometry.Frame a, EscalatorGeometry.Frame b, EscalatorDefinition.Box box, boolean tread) {
            for (double x = box.minX(); x < box.maxX() - EPSILON; x += 0.125) {
                double x1 = Math.min(box.maxX(), x + 0.125);
                for (double y = box.minY(); y < box.maxY() - EPSILON; y += 0.25) {
                    if (++work > 350_000) throw new IllegalArgumentException("volume");
                    double y1 = Math.min(box.maxY(), y + 0.25);
                    double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
                    double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
                    for (int i = 0; i < 8; i++) {
                        var frame = (i & 4) == 0 ? a : b;
                        double side = (i & 1) == 0 ? x : x1;
                        double up = (i & 2) == 0 ? y : y1;
                        Vec3 p = tread ? frame.upright(side, up, frame.center().y) : frame.offset(side, up);
                        minX = Math.min(minX, p.x);
                        minY = Math.min(minY, p.y);
                        minZ = Math.min(minZ, p.z);
                        maxX = Math.max(maxX, p.x);
                        maxY = Math.max(maxY, p.y);
                        maxZ = Math.max(maxZ, p.z);
                    }
                    fill(minX, minY, minZ, maxX, maxY, maxZ);
                }
            }
        }

        void fill(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
            int x0 = low(minX), y0 = low(minY), z0 = low(minZ);
            int x1 = high(maxX), y1 = high(maxY), z1 = high(maxZ);
            for (int y = y0; y < y1; y++) {
                int blockY = Math.floorDiv(y, GRID), localY = Math.floorMod(y, GRID);
                for (int z = z0; z < z1; z++) {
                    int blockZ = Math.floorDiv(z, GRID), localZ = Math.floorMod(z, GRID);
                    for (int x = x0; x < x1; ) {
                        int blockX = Math.floorDiv(x, GRID), localX = Math.floorMod(x, GRID);
                        int size = Math.min(x1 - x, GRID - localX);
                        var pos = new BlockPos(blockX, blockY, blockZ);
                        BitSet bits = cells.computeIfAbsent(pos, unused -> new BitSet(VOLUME));
                        if (cells.size() > CELL_LIMIT) throw new IllegalArgumentException("volume");
                        int start = index(localX, localY, localZ);
                        bits.set(start, start + size);
                        x += size;
                    }
                }
            }
        }

        private static int low(double value) { return (int) Math.floor(value * GRID + EPSILON); }
        private static int high(double value) { return (int) Math.ceil(value * GRID - EPSILON); }
    }
}
