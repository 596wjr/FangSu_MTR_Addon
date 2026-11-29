package com.fangsu.escalator;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record EscalatorDefinition(UUID id, int revision, Endpoint start, Endpoint end, Settings settings,
                                  long phaseTick, double phaseOffset) {
    public static final int VERSION = 1;
    public static final double DEFAULT_LANDING_LENGTH = 1.5;
    public static final double LANDING_PLATE_SURFACE = 0.01;
    public static final double LANDING_PLATE_THICKNESS = 0.01;

    public enum Part { BODY, STEP, HANDRAIL, START, END, RAMP }

    public enum Motion {
        FORWARD(1), BACKWARD(-1), STOPPED(0);

        public final int sign;
        Motion(int sign) { this.sign = sign; }

        public Motion next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    public record Endpoint(BlockPos pos, int rotation, double groundOffset, boolean floorResolved) {
        public Endpoint(BlockPos pos, int rotation) {
            this(pos, rotation, 0, false);
        }

        public Endpoint {
            if (rotation < 0 || rotation >= 16) throw new IllegalArgumentException("rotation");
            pos = pos.immutable();
            bounds(groundOffset, -1, 0);
        }

        public Vec3 direction() {
            double angle = rotation * (Math.PI / 8);
            return new Vec3(-Math.sin(angle), 0, Math.cos(angle));
        }

        public CompoundTag write() {
            CompoundTag tag = new CompoundTag();
            tag.putLong("pos", pos.asLong());
            tag.putInt("yaw", rotation);
            if (floorResolved) tag.putDouble("groundOffset", groundOffset);
            return tag;
        }

        public static Endpoint read(CompoundTag tag) {
            return new Endpoint(BlockPos.of(tag.getLong("pos")), tag.getInt("yaw"), tag.getDouble("groundOffset"),
                    tag.contains("groundOffset", Tag.TAG_DOUBLE));
        }
    }

    public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        public Box {
            bounds(minX, -4, 4);
            bounds(maxX, -4, 4);
            bounds(minY, -2, 4);
            bounds(maxY, -2, 4);
            bounds(minZ, -4, 4);
            bounds(maxZ, -4, 4);
            if (minX >= maxX || minY >= maxY || minZ >= maxZ) throw new IllegalArgumentException("empty box");
        }

        CompoundTag write() {
            CompoundTag tag = new CompoundTag();
            tag.putDouble("x0", minX);
            tag.putDouble("y0", minY);
            tag.putDouble("z0", minZ);
            tag.putDouble("x1", maxX);
            tag.putDouble("y1", maxY);
            tag.putDouble("z1", maxZ);
            return tag;
        }

        static Box read(CompoundTag tag) {
            return new Box(tag.getDouble("x0"), tag.getDouble("y0"), tag.getDouble("z0"),
                    tag.getDouble("x1"), tag.getDouble("y1"), tag.getDouble("z1"));
        }
    }

    public record Module(String group, double length, List<Box> boxes) {
        public Module {
            if (group.isBlank() || group.length() > 96 || boxes.size() > 16) {
                throw new IllegalArgumentException("model group");
            }
            bounds(length, 0.125, 4);
            boxes = List.copyOf(boxes);
        }

        CompoundTag write() {
            CompoundTag tag = new CompoundTag();
            tag.putString("group", group);
            tag.putDouble("length", length);
            ListTag list = new ListTag();
            for (Box box : boxes) list.add(box.write());
            tag.put("boxes", list);
            return tag;
        }

        static Module read(CompoundTag tag) {
            ListTag list = tag.getList("boxes", Tag.TAG_COMPOUND);
            if (list.size() > 16) throw new IllegalArgumentException("box count");
            List<Box> boxes = new ArrayList<>();
            for (int i = 0; i < list.size(); i++) boxes.add(Box.read(list.getCompound(i)));
            return new Module(tag.getString("group"), tag.getDouble("length"), boxes);
        }
    }

    public record Style(ResourceLocation id, ResourceLocation model, String name, double width, double offset,
                        double speed, boolean integratedEnds, boolean flipV, boolean verticalSections,
                        boolean treadOnly, double landingHeight, Map<Part, Module> parts) {
        public Style {
            if (name.isBlank() || name.length() > 128 || id.toString().length() > 128
                    || model.toString().length() > 192
                    || !(model.getPath().endsWith(".bbmodel") || model.getPath().endsWith(".obj"))) {
                throw new IllegalArgumentException("style metadata");
            }
            bounds(width, 0.5, 4);
            bounds(offset, -1, 1);
            bounds(speed, 0.1, 3);
            bounds(landingHeight, 0, 0.25);
            parts = Map.copyOf(parts);
            if (integratedEnds && !(parts.containsKey(Part.START) && parts.containsKey(Part.END))) {
                throw new IllegalArgumentException("integrated ends require two modules");
            }
            Module step = parts.get(Part.STEP);
            if (!parts.containsKey(Part.BODY) || step == null || step.boxes().stream().noneMatch(box ->
                    box.minZ() == 0 && box.maxZ() == step.length() && box.maxY() == 0)) {
                throw new IllegalArgumentException("continuous tread required");
            }
            for (Map.Entry<Part, Module> entry : parts.entrySet()) {
                Module module = entry.getValue();
                for (Box box : module.boxes()) {
                    bounds(box.minX(), -width / 2, width / 2);
                    bounds(box.maxX(), -width / 2, width / 2);
                    double start = entry.getKey() == Part.END ? -module.length() : 0;
                    double end = entry.getKey() == Part.END ? 0 : module.length();
                    bounds(box.minZ(), start, end);
                    bounds(box.maxZ(), start, end);
                }
            }
        }

        public double firstEndLength() { return integratedEnds ? parts.get(Part.START).length() : 0; }
        public double lastEndLength() { return integratedEnds ? parts.get(Part.END).length() : 0; }

        public boolean hasStationFloor() {
            return integratedEnds && isStationModel(model);
        }

        static boolean isStationModel(ResourceLocation model) {
            return model.getNamespace().equals("fangsu") && (model.getPath().equals("escalator/escalator_2_station.bbmodel")
                    || model.getPath().equals("escalator/escalator_1_5_station.bbmodel"));
        }

        public CompoundTag write() {
            CompoundTag tag = new CompoundTag();
            tag.putString("id", id.toString());
            tag.putString("model", model.toString());
            tag.putString("name", name);
            tag.putDouble("width", width);
            tag.putDouble("offset", offset);
            tag.putDouble("speed", speed);
            tag.putBoolean("integratedEnds", integratedEnds);
            tag.putBoolean("flipV", flipV);
            tag.putBoolean("verticalSections", verticalSections);
            tag.putBoolean("treadOnly", treadOnly);
            tag.putDouble("landingHeight", landingHeight);
            CompoundTag modules = new CompoundTag();
            parts.forEach((key, part) -> modules.put(key.name(), part.write()));
            tag.put("parts", modules);
            return tag;
        }

        public static Style read(CompoundTag tag) {
            Map<Part, Module> parts = new EnumMap<>(Part.class);
            CompoundTag modules = tag.getCompound("parts");
            for (Part part : Part.values()) {
                if (modules.contains(part.name(), Tag.TAG_COMPOUND)) parts.put(part, Module.read(modules.getCompound(part.name())));
            }
            ResourceLocation model = new ResourceLocation(tag.getString("model"));
            return new Style(new ResourceLocation(tag.getString("id")), model,
                    tag.getString("name"), tag.getDouble("width"), tag.getDouble("offset"),
                    tag.getDouble("speed"), tag.getBoolean("integratedEnds"),
                    tag.getBoolean("flipV"), tag.getBoolean("verticalSections"),
                    tag.contains("treadOnly", Tag.TAG_BYTE) ? tag.getBoolean("treadOnly") : isStationModel(model),
                    tag.contains("landingHeight", Tag.TAG_DOUBLE) ? tag.getDouble("landingHeight") : 0.125, parts);
        }
    }

    public record Settings(Style style, double first, double last, Motion motion, double speed) {
        public Settings(Style style, double first, double last, Motion motion) {
            this(style, first, last, motion, style.speed());
        }

        public Settings {
            bounds(first, 0, 32);
            bounds(last, 0, 32);
            bounds(speed, 0.1, 3);
        }

        public CompoundTag write() {
            CompoundTag tag = new CompoundTag();
            tag.put("style", style.write());
            tag.putDouble("first", first);
            tag.putDouble("last", last);
            tag.putString("motion", motion.name());
            tag.putDouble("speed", speed);
            return tag;
        }

        public static Settings read(CompoundTag tag) {
            var style = Style.read(tag.getCompound("style"));
            return new Settings(style, tag.getDouble("first"), tag.getDouble("last"),
                    Motion.valueOf(tag.getString("motion")),
                    tag.contains("speed", Tag.TAG_ANY_NUMERIC) ? tag.getDouble("speed") : style.speed());
        }
    }

    public double phase(double tick) {
        return phaseOffset + (tick - phaseTick) * settings.speed() * settings.motion().sign / 20;
    }

    public EscalatorDefinition withSettings(Settings changed, long tick) {
        return new EscalatorDefinition(id, revision + 1, start, end, changed, tick, phase(tick));
    }

    public CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", VERSION);
        tag.putUUID("id", id);
        tag.putInt("revision", revision);
        tag.put("start", start.write());
        tag.put("end", end.write());
        tag.put("settings", settings.write());
        tag.putLong("phaseTick", phaseTick);
        tag.putDouble("phaseOffset", phaseOffset);
        return tag;
    }

    public static EscalatorDefinition read(CompoundTag tag) {
        if (tag.getInt("version") != VERSION || !Double.isFinite(tag.getDouble("phaseOffset"))) {
            throw new IllegalArgumentException("escalator save version");
        }
        return new EscalatorDefinition(tag.getUUID("id"), tag.getInt("revision"),
                Endpoint.read(tag.getCompound("start")), Endpoint.read(tag.getCompound("end")),
                Settings.read(tag.getCompound("settings")), tag.getLong("phaseTick"), tag.getDouble("phaseOffset"));
    }

    private static void bounds(double value, double min, double max) {
        if (!Double.isFinite(value) || value < min || value > max) throw new IllegalArgumentException("value out of range");
    }
}
