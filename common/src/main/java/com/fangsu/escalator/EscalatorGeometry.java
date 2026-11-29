package com.fangsu.escalator;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class EscalatorGeometry {
    private static final double EPSILON = 1e-7;
    private static final double MAX_SPAN = 128;
    private static final double MAX_GRADE = Math.tan(Math.toRadians(67.5));
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final double[] HANDLES = {1.0 / 6, 1.0 / 8, 1.0 / 5, 1.0 / 4};

    private EscalatorGeometry() { }

    public record Frame(Vec3 center, Vec3 forward, Vec3 right, Vec3 up) {
        public Vec3 offset(double x, double y) {
            return center.add(right.scale(x)).add(up.scale(y));
        }

        public Vec3 upright(double x, double y, double height) {
            return new Vec3(center.x + right.x * x, height + y, center.z + right.z * x);
        }
    }

    public record Profile(double length, double rise, double transition, double grade) {
        public static Profile of(double length, double rise) {
            if (length < 1e-6) throw new IllegalArgumentException("space");
            double transition = Math.abs(rise) < EPSILON ? 0 : Math.min(2, length / 4);
            double grade = rise / (length - transition);
            if (Math.abs(grade) > MAX_GRADE + EPSILON) throw new IllegalArgumentException("steep");
            return new Profile(length, rise, transition, grade);
        }

        public double height(double distance) {
            double s = Mth.clamp(distance, 0, length);
            if (transition > 0 && s < transition) return grade * transition * integral(s / transition);
            if (transition > 0 && s > length - transition) return rise - grade * transition * integral((length - s) / transition);
            return grade * (s - transition / 2);
        }

        public double slope(double distance) {
            if (distance < 0 || distance > length || transition == 0) return 0;
            double u = Mth.clamp(Math.min(distance, length - distance) / transition, 0, 1);
            return grade * u * u * (3 - 2 * u);
        }

        private static double integral(double u) {
            return u * u * u * (1 - u / 2);
        }
    }

    private record Planar(Vec3 point, Vec3 tangent, double distance) { }

    public static final class Path {
        private final Frame[] frames;
        private final double[] distances;
        private final double[] seams;
        private final double slopeDegrees;
        private final boolean verticalSections;

        private Path(Frame[] frames, double[] distances, double[] seams, double slopeDegrees, boolean verticalSections) {
            this.frames = frames;
            this.distances = distances;
            this.seams = seams;
            this.slopeDegrees = slopeDegrees;
            this.verticalSections = verticalSections;
        }

        public double length() { return distances[distances.length - 1]; }
        public double slopeDegrees() { return slopeDegrees; }
        public boolean isRamp() { return Math.abs(slopeDegrees) < 22.5 - EPSILON; }
        public double[] seams() { return seams.clone(); }

        public Frame sample(double mileage) {
            double d = Mth.clamp(mileage, 0, length());
            int index = Arrays.binarySearch(distances, d);
            if (index >= 0) return frames[index];
            int end = -index - 1;
            int start = end - 1;
            double t = (d - distances[start]) / (distances[end] - distances[start]);
            return frame(frames[start].center().lerp(frames[end].center(), t),
                    frames[start].forward().lerp(frames[end].forward(), t), verticalSections);
        }

        public boolean isAffine(double from, double to) {
            if (to <= from) return true;
            int first = Arrays.binarySearch(distances, Mth.clamp(from, 0, length()));
            int last = Arrays.binarySearch(distances, Mth.clamp(to, 0, length()));
            if (first < 0) first = -first - 2;
            if (last < 0) last = -last - 1;
            Vec3 direction = frames[first].forward();
            if (frames[last].forward().distanceToSqr(direction) > 1e-12) return false;
            for (int i = first + 1; i < last; i++) {
                if (frames[i].forward().distanceToSqr(direction) > 1e-12) return false;
            }
            return true;
        }

        public double closest(Vec3 point) {
            return closest(point, true);
        }

        public double closestHorizontal(Vec3 point) {
            return closest(point, false);
        }

        private double closest(Vec3 point, boolean includeHeight) {
            double best = Double.POSITIVE_INFINITY;
            double distance = 0;
            for (int i = 1; i < frames.length; i++) {
                Vec3 a = frames[i - 1].center();
                Vec3 b = frames[i].center();
                double dx = b.x - a.x, dy = includeHeight ? b.y - a.y : 0, dz = b.z - a.z;
                double x = point.x - a.x, y = includeHeight ? point.y - a.y : 0, z = point.z - a.z;
                double t = Mth.clamp((x * dx + y * dy + z * dz) / (dx * dx + dy * dy + dz * dz), 0, 1);
                x -= t * dx;
                y -= t * dy;
                z -= t * dz;
                double error = x * x + y * y + z * z;
                if (error < best) {
                    best = error;
                    distance = Mth.lerp(t, distances[i - 1], distances[i]);
                }
            }
            return distance;
        }
    }

    public static Path plan(EscalatorDefinition definition) {
        var settings = definition.settings();
        var style = settings.style();
        double first = settings.first(), last = settings.last();
        if (style.hasStationFloor()) {
            if (definition.start().floorResolved()) first = Math.max(first, style.firstEndLength());
            if (definition.end().floorResolved()) last = Math.max(last, style.lastEndLength());
        }
        Vec3 forward = definition.start().direction();
        Vec3 finish = definition.end().direction().scale(-1);
        Vec3 start = anchor(definition.start(), forward, settings.style());
        Vec3 end = anchor(definition.end(), finish, settings.style());
        if (settings.style().integratedEnds()) {
            // 两端从节点所在格的入口边缘接入，方便在相邻格铺独立检修盖板。
            start = start.subtract(forward.scale(0.5 / Math.max(Math.abs(forward.x), Math.abs(forward.z))));
            end = end.add(finish.scale(0.5 / Math.max(Math.abs(finish.x), Math.abs(finish.z))));
        }
        if (start.distanceTo(end) > MAX_SPAN || definition.start().pos().equals(definition.end().pos())) {
            throw new IllegalArgumentException("space");
        }
        Vec3 startXZ = new Vec3(start.x, 0, start.z);
        Vec3 endXZ = new Vec3(end.x, 0, end.z);
        Vec3 a = startXZ.add(forward.scale(first));
        Vec3 b = endXZ.subtract(finish.scale(last));
        double chord = a.distanceTo(b);
        if (chord < 0.5 || b.subtract(a).dot(endXZ.subtract(startXZ)) < 0) {
            throw new IllegalArgumentException("space");
        }
        List<Planar> middle = null;
        for (double ratio : HANDLES) {
            middle = curve(a, b, forward, finish, chord * ratio, settings.style().width() / 2 + 0.25);
            if (middle != null) break;
        }
        if (middle == null) throw new IllegalArgumentException("curve");
        double curveLength = middle.get(middle.size() - 1).distance();
        Profile profile = Profile.of(curveLength, end.y - start.y);
        if (curveLength + first + last > MAX_SPAN * 1.5) {
            throw new IllegalArgumentException("space");
        }

        List<Planar> points = new ArrayList<>();
        line(points, startXZ, forward, first, 0, false);
        for (Planar p : middle) points.add(new Planar(p.point(), p.tangent(), first + p.distance()));
        line(points, b, finish, last, first + curveLength, true);
        if (crosses(points, settings.style().width())) throw new IllegalArgumentException("curve");
        Frame[] frames = new Frame[points.size()];
        double[] distances = new double[points.size()];
        double[] boundaries = {first, first + profile.transition(),
                first + curveLength - profile.transition(), first + curveLength};
        double[] seams = new double[boundaries.length];
        for (int i = 0; i < frames.length; i++) {
            Planar point = points.get(i);
            double s = point.distance() - first;
            frames[i] = frame(point.point().add(0, start.y + profile.height(s), 0),
                    point.tangent().add(0, profile.slope(s), 0), settings.style().verticalSections());
            if (i == 0) continue;
            distances[i] = distances[i - 1] + frames[i - 1].center().distanceTo(frames[i].center());
            double from = points.get(i - 1).distance();
            for (int j = 0; j < boundaries.length; j++) {
                if (boundaries[j] > from && boundaries[j] <= point.distance()) {
                    seams[j] = Mth.lerp((boundaries[j] - from) / (point.distance() - from), distances[i - 1], distances[i]);
                }
            }
        }
        if (distances[distances.length - 1] < settings.style().firstEndLength() + settings.style().lastEndLength() + 0.125) {
            throw new IllegalArgumentException("space");
        }
        checkSectionClearance(frames, settings.style());
        return new Path(frames, distances, seams, Math.toDegrees(Math.atan(profile.grade())), settings.style().verticalSections());
    }

    private static void checkSectionClearance(Frame[] frames, EscalatorDefinition.Style style) {
        double minY = 0, maxY = 0;
        for (var part : style.parts().entrySet()) {
            if (part.getKey() == EscalatorDefinition.Part.STEP || part.getKey() == EscalatorDefinition.Part.RAMP) continue;
            for (var box : part.getValue().boxes()) {
                minY = Math.min(minY, box.minY());
                maxY = Math.max(maxY, box.maxY());
            }
        }
        double[] sides = {-style.width() / 2, style.width() / 2};
        double[] heights = {minY, maxY};
        // 防止过短的上下过渡让较高的侧板反折，也覆盖转向与爬升叠加的情况。
        for (int i = 1; i < frames.length; i++) {
            Frame a = frames[i - 1], b = frames[i];
            Vec3 forward = a.forward().add(b.forward()).scale(0.5);
            double minAdvance = a.center().distanceTo(b.center()) * 0.05;
            for (double x : sides) {
                for (double y : heights) {
                    if (b.offset(x, y).subtract(a.offset(x, y)).dot(forward) < minAdvance) {
                        throw new IllegalArgumentException("curve");
                    }
                }
            }
        }
    }

    private static Vec3 anchor(EscalatorDefinition.Endpoint endpoint, Vec3 forward, EscalatorDefinition.Style style) {
        var pos = endpoint.pos();
        boolean groundedFloor = style.hasStationFloor() && endpoint.floorResolved();
        double height = groundedFloor ? endpoint.groundOffset() + EscalatorDefinition.LANDING_PLATE_SURFACE : style.landingHeight();
        return new Vec3(pos.getX() + 0.5, pos.getY() + height, pos.getZ() + 0.5)
                .add(UP.cross(forward).scale(style.offset()));
    }

    private static void line(List<Planar> out, Vec3 start, Vec3 forward, double length, double base, boolean includeEnd) {
        int count = (int) Math.ceil(length * 16);
        for (int i = includeEnd ? 1 : 0; i < count + (includeEnd ? 1 : 0); i++) {
            double s = i * length / count;
            out.add(new Planar(start.add(forward.scale(s)), forward, base + s));
        }
    }

    private static List<Planar> curve(Vec3 start, Vec3 end, Vec3 first, Vec3 last, double handle, double minRadius) {
        Vec3[] control = {start, start.add(first.scale(handle)), start.add(first.scale(2 * handle)),
                end.subtract(last.scale(2 * handle)), end.subtract(last.scale(handle)), end};
        Vec3[] derivative = derivative(control);
        Vec3[] acceleration = derivative(derivative);
        int count = Math.max(16, (int) Math.ceil(start.distanceTo(end) * 24));
        List<Planar> result = new ArrayList<>(count + 1);
        double length = 0;
        Vec3 prior = start;
        for (int i = 0; i <= count; i++) {
            double t = (double) i / count;
            Vec3 point = evaluate(control, t);
            Vec3 tangent = evaluate(derivative, t);
            Vec3 second = evaluate(acceleration, t);
            double speed = tangent.length();
            if (speed < EPSILON || tangent.cross(second).length() * minRadius > speed * speed * speed + EPSILON) {
                return null;
            }
            length += prior.distanceTo(point);
            result.add(new Planar(point, tangent.scale(1 / speed), length));
            prior = point;
        }
        return result;
    }

    private static Vec3[] derivative(Vec3[] points) {
        Vec3[] result = new Vec3[points.length - 1];
        for (int i = 0; i < result.length; i++) result[i] = points[i + 1].subtract(points[i]).scale(result.length);
        return result;
    }

    private static Vec3 evaluate(Vec3[] points, double t) {
        Vec3 result = Vec3.ZERO;
        double weight = Math.pow(1 - t, points.length - 1);
        if (t == 1) return points[points.length - 1];
        for (int i = 0; i < points.length; i++) {
            result = result.add(points[i].scale(weight));
            weight *= (points.length - 1.0 - i) / (i + 1) * t / (1 - t);
        }
        return result;
    }

    private static boolean crosses(List<Planar> points, double width) {
        double safeSpacing = Math.max(2, width * 2);
        for (int i = 0; i < points.size(); i += 4) {
            Planar a = points.get(i);
            for (int j = i + 4; j < points.size(); j += 4) {
                Planar b = points.get(j);
                if (b.distance() - a.distance() > safeSpacing
                        && a.point().distanceToSqr(b.point()) < width * width) return true;
            }
        }
        return false;
    }

    private static Frame frame(Vec3 point, Vec3 tangent, boolean verticalSections) {
        Vec3 forward = tangent.normalize();
        Vec3 right = UP.cross(forward).normalize();
        return new Frame(point, forward, right, verticalSections ? UP : forward.cross(right).normalize());
    }
}
