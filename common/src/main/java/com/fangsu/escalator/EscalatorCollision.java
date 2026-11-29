package com.fangsu.escalator;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.ArrayVoxelShape;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

import static com.fangsu.escalator.EscalatorDefinition.Part;

public final class EscalatorCollision {
    private static final int GRID = 16;
    private static final int PLANE = GRID * GRID;
    private static final int VOLUME = PLANE * GRID;
    private static final int ENCODED_VOLUME = VOLUME + PLANE;
    private static final int RUN_BITS = 13;
    private static final int RUN_MASK = (1 << RUN_BITS) - 1;
    private static final double[] AXIS = new double[GRID + 1];
    private static final double[] PLATE_AXIS = new double[GRID + 2];

    static {
        for (int i = 0; i <= GRID; i++) AXIS[i] = i / (double) GRID;
        PLATE_AXIS[1] = EscalatorDefinition.LANDING_PLATE_THICKNESS;
        System.arraycopy(AXIS, 1, PLATE_AXIS, 2, GRID);
    }
    private static final double EPSILON = 1e-7;
    public static final int CELL_LIMIT = 4096;

    private EscalatorCollision() { }

    private static final class GridShape extends ArrayVoxelShape {
        GridShape(BitSetDiscreteVoxelShape grid, boolean hasPlate) {
            super(grid, AXIS, hasPlate ? PLATE_AXIS : AXIS, AXIS);
        }
    }

    public static final class Cell {
        private final BitSet bits;
        private VoxelShape shape;
        private List<AABB> supportBoxes;

        private Cell(BitSet bits) { this.bits = bits; }

        public static Cell read(CompoundTag tag) {
            if (tag.contains("shapeRuns", Tag.TAG_INT_ARRAY)) {
                int[] runs = tag.getIntArray("shapeRuns");
                if (runs.length > ENCODED_VOLUME / 2) throw new IllegalArgumentException("escalator cell");
                BitSet bits = new BitSet(ENCODED_VOLUME);
                for (int run : runs) {
                    int start = run >>> RUN_BITS;
                    int end = start + (run & RUN_MASK);
                    if (end > ENCODED_VOLUME || end <= start) throw new IllegalArgumentException("escalator cell");
                    bits.set(start, end);
                }
                return new Cell(bits);
            }
            return read(tag.getLongArray("shape"));
        }

        public static Cell read(long[] data) {
            if (data.length > ENCODED_VOLUME / Long.SIZE) throw new IllegalArgumentException("escalator cell");
            return new Cell(BitSet.valueOf(data));
        }

        public void write(CompoundTag tag) {
            long[] words = bits.toLongArray();
            int[] runs = new int[words.length * 2];
            int size = 0;
            for (int start = bits.nextSetBit(0); start >= 0 && size < runs.length; ) {
                int end = bits.nextClearBit(start);
                runs[size++] = (start << RUN_BITS) | (end - start);
                start = bits.nextSetBit(end);
            }
            if (size < runs.length) tag.putIntArray("shapeRuns", Arrays.copyOf(runs, size));
            else tag.putLongArray("shape", words);
        }

        public boolean intersects(Cell other) {
            return bits.intersects(other.bits) || plateIntersects(bits, other.bits) || plateIntersects(other.bits, bits);
        }

        private static boolean plateIntersects(BitSet plate, BitSet body) {
            for (int i = plate.nextSetBit(VOLUME); i >= 0; i = plate.nextSetBit(i + 1)) {
                if (body.get(i - VOLUME)) return true;
            }
            return false;
        }

        public VoxelShape shape() {
            if (shape == null) shape = gridShape(bits);
            return shape;
        }

        public List<AABB> supportBoxes() {
            if (supportBoxes == null) supportBoxes = shape().toAabbs();
            return supportBoxes;
        }

        public static VoxelShape combine(Iterable<Cell> cells) {
            var iterator = cells.iterator();
            if (!iterator.hasNext()) return Shapes.empty();
            Cell first = iterator.next();
            if (!iterator.hasNext()) return first.shape();
            BitSet union = (BitSet) first.bits.clone();
            iterator.forEachRemaining(cell -> union.or(cell.bits));
            return gridShape(union);
        }

        public Cell underside(Iterable<Cell> cells) {
            BitSet fill = new BitSet(VOLUME);
            for (int column = 0; column < PLANE; column++) {
                if (bits.get(column)) continue;
                for (int cell = column + PLANE; cell < VOLUME; cell += PLANE) {
                    if (!bits.get(cell)) continue;
                    for (int below = column; below < cell; below += PLANE) fill.set(below);
                    break;
                }
            }
            for (Cell cell : cells) {
                fill.andNot(cell.bits);
                for (int i = cell.bits.nextSetBit(VOLUME); i >= 0; i = cell.bits.nextSetBit(i + 1)) fill.clear(i - VOLUME);
            }
            return new Cell(fill);
        }

        private static VoxelShape gridShape(BitSet bits) {
            if (bits.isEmpty()) return Shapes.empty();
            boolean hasPlate = bits.length() > VOLUME;
            var grid = new BitSetDiscreteVoxelShape(GRID, hasPlate ? GRID + 1 : GRID, GRID);
            for (int i = bits.nextSetBit(0); i >= 0 && i < VOLUME; i = bits.nextSetBit(i + 1)) {
                int x = i % GRID, y = i / PLANE, z = i / GRID % GRID;
                if (hasPlate && y == 0) grid.fill(x, 0, z);
                grid.fill(x, y + (hasPlate ? 1 : 0), z);
            }
            for (int i = bits.nextSetBit(VOLUME); i >= 0; i = bits.nextSetBit(i + 1)) {
                grid.fill(i % GRID, 0, i / GRID % GRID);
            }
            return new GridShape(grid, hasPlate);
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
            if (part == Part.RAMP && !path.isRamp()
                    || part == Part.STEP && path.isRamp() && style.parts().containsKey(Part.RAMP)) continue;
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
                    raster.sample(path, base, limit, box, part == Part.STEP && !path.isRamp());
                }
            }
        }
        Map<BlockPos, Cell> cells = new HashMap<>();
        Map<BitSet, Cell> shared = new HashMap<>();
        raster.cells.forEach((pos, bits) -> cells.put(pos, shared.computeIfAbsent(bits, Cell::new)));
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
            boolean thinPlate = Math.abs(minY - Math.rint(minY)) < EPSILON
                    && Math.abs(maxY - minY - EscalatorDefinition.LANDING_PLATE_THICKNESS) < EPSILON;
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
                        int start = index(localX, localY, localZ) + (thinPlate ? VOLUME : 0);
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
