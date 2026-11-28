package com.fangsu.escalator.client;

import com.fangsu.escalator.EscalatorDefinition.Box;
import com.fangsu.escalator.EscalatorDefinition.Part;
import com.fangsu.escalator.EscalatorGeometry;
import com.fangsu.render.sowcer.batch.MaterialProp;
import com.fangsu.render.sowcer.math.Vector3f;
import com.fangsu.render.sowcerext.model.Face;
import com.fangsu.render.sowcerext.model.RawMesh;
import com.fangsu.render.sowcerext.model.RawModel;
import com.fangsu.render.sowcerext.model.Vertex;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

final class EscalatorMeshBuilder {
    private static final int FACE_LIMIT = 60_000;
    private static final double EPSILON = 1e-6;
    private static final Vec3 UP = new Vec3(0, 1, 0);

    private record Triangle(MaterialProp material, Vertex a, Vertex b, Vertex c) {
        List<Vertex> vertices() { return List.of(a, b, c); }
    }

    record Template(Part part, double length, List<Triangle> triangles) { }

    private EscalatorMeshBuilder() { }

    static Template template(RawModel model, Part part, double length) {
        List<Triangle> triangles = new ArrayList<>();
        double start = part == Part.END ? -length : 0;
        double end = part == Part.END ? 0 : length;
        for (RawMesh mesh : model.meshList.values()) {
            for (Face face : mesh.faces) {
                if (face.vertices.length < 3) continue;
                for (int i = 1; i < face.vertices.length - 1; i++) {
                    var triangle = new Triangle(mesh.materialProp, mesh.vertices.get(face.vertices[0]),
                            mesh.vertices.get(face.vertices[i]), mesh.vertices.get(face.vertices[i + 1]));
                    split(triangles, triangle, start, end);
                    if (triangles.size() > FACE_LIMIT) throw new IllegalArgumentException("escalator model too detailed");
                }
            }
        }
        return new Template(part, length, List.copyOf(triangles));
    }

    private static void split(List<Triangle> output, Triangle triangle, double start, double end) {
        List<Vertex> vertices = triangle.vertices();
        double min = Math.min(triangle.a().position.z(), Math.min(triangle.b().position.z(), triangle.c().position.z()));
        double max = Math.max(triangle.a().position.z(), Math.max(triangle.b().position.z(), triangle.c().position.z()));
        if (max < start - EPSILON || min > end + EPSILON) return;
        if (max - min < EPSILON) {
            output.add(triangle);
            return;
        }
        for (double z = start; z < end - EPSILON; z += 0.125) {
            double next = Math.min(end, z + 0.125);
            if (max <= z || min >= next) continue;
            var polygon = clip(clip(vertices, z, true), next, false);
            for (int i = 1; i + 1 < polygon.size(); i++) {
                output.add(new Triangle(triangle.material(), polygon.get(0), polygon.get(i), polygon.get(i + 1)));
            }
        }
    }

    static void append(RawModel out, Template template, EscalatorGeometry.Path path, Vec3 origin, double base,
                       double from, double to, boolean integratedEnds) {
        boolean fixed = !integratedEnds && (template.part() == Part.START || template.part() == Part.END);
        boolean step = template.part() == Part.STEP;
        double height = path.sample(base + template.length() / 2).center().y;
        double limit = to - base;
        double[] seams = path.seams();
        for (Triangle triangle : template.triangles()) {
            List<Vertex> polygon = triangle.vertices();
            if (!fixed) {
                if (from > base || template.part() == Part.END) {
                    polygon = clip(polygon, from - base, true);
                }
                if (limit < template.length()) polygon = clip(polygon, limit, false);
            }
            if (polygon.size() < 3) continue;
            appendWithSeams(out, triangle.material(), polygon, path, origin, base, fixed, step, height, seams);
        }
    }

    private static void appendWithSeams(RawModel out, MaterialProp material, List<Vertex> polygon, EscalatorGeometry.Path path,
                                        Vec3 origin, double base, boolean fixed, boolean step, double height, double[] seams) {
        if (!fixed && !step) {
            for (double seam : seams) {
                double local = seam - base;
                if (polygon.stream().anyMatch(v -> v.position.z() < local - EPSILON)
                        && polygon.stream().anyMatch(v -> v.position.z() > local + EPSILON)) {
                    emit(out, material, clip(polygon, local, false), path, origin, base, false, false, height);
                    polygon = clip(polygon, local, true);
                }
            }
        }
        emit(out, material, polygon, path, origin, base, fixed, step, height);
    }

    private static void emit(RawModel out, MaterialProp material, List<Vertex> polygon, EscalatorGeometry.Path path,
                             Vec3 origin, double base, boolean fixed, boolean step, double height) {
        if (polygon.size() < 3) return;
        RawMesh mesh = out.meshList.computeIfAbsent(material, key -> new RawMesh(key.copy()));
        Vertex a = transform(polygon.get(0), path, origin, base, fixed, step, height);
        Vertex b = transform(polygon.get(1), path, origin, base, fixed, step, height);
        for (int i = 2; i < polygon.size(); i++) {
            Vertex c = transform(polygon.get(i), path, origin, base, fixed, step, height);
            addTriangle(mesh, a, b, c);
            b = c;
        }
    }

    private static Vertex transform(Vertex source, EscalatorGeometry.Path path, Vec3 origin, double base,
                                    boolean fixed, boolean step, double height) {
        double x = source.position.x(), y = source.position.y(), z = source.position.z();
        double d = fixed ? base : base + z;
        var frame = path.sample(d);
        Vec3 point = fixed ? frame.offset(x, y).add(frame.forward().scale(z)) : position(frame, x, y, step, height);
        Vec3 right = frame.right();
        Vec3 up = step ? UP : frame.up();
        Vec3 along = frame.forward();
        if (!fixed) {
            double before = Math.max(0, d - 0.001);
            double after = Math.min(path.length(), d + 0.001);
            if (after > before) {
                along = position(path.sample(after), x, y, step, height)
                        .subtract(position(path.sample(before), x, y, step, height)).scale(1 / (after - before));
            }
        }
        // 逆转置的余因子形式适用于实际拉伸与弯曲，避免沿用直模块的旧高光。
        Vec3 normal = up.cross(along).scale(source.normal.x())
                .add(along.cross(right).scale(source.normal.y()))
                .add(right.cross(up).scale(source.normal.z())).normalize();
        Vertex output = source.copy();
        output.position = vector(point.subtract(origin));
        output.normal = vector(normal);
        return output;
    }

    private static Vec3 position(EscalatorGeometry.Frame frame, double x, double y, boolean step, double height) {
        return step ? frame.upright(x, y, height) : frame.offset(x, y);
    }

    private static List<Vertex> clip(List<Vertex> polygon, double boundary, boolean above) {
        if (polygon.isEmpty()) return polygon;
        List<Vertex> out = new ArrayList<>(polygon.size() + 1);
        Vertex last = polygon.get(polygon.size() - 1);
        boolean lastIn = in(last, boundary, above);
        for (Vertex next : polygon) {
            boolean nextIn = in(next, boundary, above);
            if (lastIn != nextIn) out.add(interpolate(last, next, boundary));
            if (nextIn) out.add(next);
            last = next;
            lastIn = nextIn;
        }
        return out;
    }

    private static boolean in(Vertex vertex, double z, boolean above) {
        return above ? vertex.position.z() >= z : vertex.position.z() <= z;
    }

    private static Vertex interpolate(Vertex a, Vertex b, double z) {
        double t = (z - a.position.z()) / (b.position.z() - a.position.z());
        Vertex v = a.copy();
        v.position = new Vector3f(lerp(a.position.x(), b.position.x(), t), lerp(a.position.y(), b.position.y(), t), (float) z);
        v.normal = new Vector3f(lerp(a.normal.x(), b.normal.x(), t), lerp(a.normal.y(), b.normal.y(), t), lerp(a.normal.z(), b.normal.z(), t));
        v.u = lerp(a.u, b.u, t);
        v.v = lerp(a.v, b.v, t);
        return v;
    }

    private static float lerp(float a, float b, double t) { return (float) (a + (b - a) * t); }

    private static void addTriangle(RawMesh mesh, Vertex a, Vertex b, Vertex c) {
        Vec3 normal = point(b).subtract(point(a)).cross(point(c).subtract(point(a)));
        if (normal.lengthSqr() < 1e-14) return;
        int i = mesh.vertices.size();
        for (Vertex source : List.of(a, b, c)) {
            if (source.normal.x() == 0 && source.normal.y() == 0 && source.normal.z() == 0) {
                var safe = source.copy();
                safe.normal = vector(normal.normalize());
                mesh.vertices.add(safe);
            } else mesh.vertices.add(source);
        }
        mesh.faces.add(new Face(new int[]{i, i + 1, i + 2}));
    }

    static RawModel fallback(List<Box> boxes) {
        RawModel out = new RawModel();
        MaterialProp material = new MaterialProp();
        material.texture = new ResourceLocation("minecraft", "textures/block/iron_block.png");
        RawMesh mesh = new RawMesh(material);
        mesh.setRenderType("exterior");
        for (Box box : boxes) cube(mesh, box);
        out.append(mesh);
        out.generateNormals();
        return out;
    }

    private static void cube(RawMesh mesh, Box box) {
        Vec3[] corners = new Vec3[8];
        for (int i = 0; i < 8; i++) {
            corners[i] = new Vec3((i & 1) == 0 ? box.minX() : box.maxX(),
                    (i & 2) == 0 ? box.minY() : box.maxY(), (i & 4) == 0 ? box.minZ() : box.maxZ());
        }
        int[][] faces = {{0, 4, 6, 2}, {1, 3, 7, 5}, {0, 1, 5, 4}, {2, 6, 7, 3}, {0, 2, 3, 1}, {4, 5, 7, 6}};
        for (int[] face : faces) {
            int base = mesh.vertices.size();
            for (int i = 0; i < 4; i++) {
                Vertex vertex = new Vertex(vector(corners[face[i]]));
                vertex.u = i == 1 || i == 2 ? 1 : 0;
                vertex.v = i >= 2 ? 1 : 0;
                mesh.vertices.add(vertex);
            }
            mesh.faces.add(new Face(new int[]{base, base + 1, base + 2}));
            mesh.faces.add(new Face(new int[]{base, base + 2, base + 3}));
        }
    }

    private static Vec3 point(Vertex v) { return new Vec3(v.position.x(), v.position.y(), v.position.z()); }
    private static Vector3f vector(Vec3 v) { return new Vector3f((float) v.x, (float) v.y, (float) v.z); }
}
