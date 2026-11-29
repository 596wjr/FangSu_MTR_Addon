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
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.List;

final class EscalatorMeshBuilder {
    private static final int FACE_LIMIT = 60_000;
    private static final double EPSILON = 1e-6;
    private static final Vec3 UP = new Vec3(0, 1, 0);
    static final ResourceLocation VANILLA_GLASS = new ResourceLocation("minecraft", "textures/block/glass.png");

    private record Triangle(MaterialProp material, Vertex a, Vertex b, Vertex c) {
        List<Vertex> vertices() { return List.of(a, b, c); }
    }

    record Template(Part part, double length, List<Triangle> triangles, List<Triangle> linear) { }

    private EscalatorMeshBuilder() { }

    static Template template(RawModel model, Part part, double length) {
        return template(model, part, length, false);
    }

    static Template template(RawModel model, Part part, double length, boolean cutoutGlass) {
        List<Triangle> triangles = new ArrayList<>();
        List<Triangle> linear = new ArrayList<>();
        double start = part == Part.END ? -length : 0;
        double end = part == Part.END ? 0 : length;
        double interval = part == Part.STEP || part == Part.RAMP || part == Part.HANDRAIL ? 0.25 : 0.125;
        for (RawMesh mesh : model.meshList.values()) {
            MaterialProp material = mesh.materialProp;
            if (cutoutGlass && material.translucent && VANILLA_GLASS.equals(material.texture)
                    && "rendertype_entity_translucent_cull".equals(material.shaderName)) {
                material = material.copy();
                material.translucent = false;
                material.shaderName = "rendertype_entity_cutout";
            }
            for (Face face : mesh.faces) {
                if (face.vertices.length < 3) continue;
                for (int i = 1; i < face.vertices.length - 1; i++) {
                    var triangle = new Triangle(material, mesh.vertices.get(face.vertices[0]),
                            mesh.vertices.get(face.vertices[i]), mesh.vertices.get(face.vertices[i + 1]));
                    split(triangles, triangle, start, end, interval);
                    split(linear, triangle, start, end, length);
                    if (triangles.size() > FACE_LIMIT) throw new IllegalArgumentException("escalator model too detailed");
                }
            }
        }
        return new Template(part, length, List.copyOf(triangles), List.copyOf(linear));
    }

    private static void split(List<Triangle> output, Triangle triangle, double start, double end, double interval) {
        double min = Math.min(triangle.a().position.z(), Math.min(triangle.b().position.z(), triangle.c().position.z()));
        double max = Math.max(triangle.a().position.z(), Math.max(triangle.b().position.z(), triangle.c().position.z()));
        if (max < start - EPSILON || min > end + EPSILON) return;
        if (max - min < EPSILON) {
            output.add(triangle);
            return;
        }
        var vertices = triangle.vertices();
        for (double z = start; z < end - EPSILON; z += interval) {
            double next = Math.min(end, z + interval);
            if (max <= z || min >= next) continue;
            if (min >= z && max <= next) {
                output.add(triangle);
                return;
            }
            var polygon = min < z ? clip(vertices, z, true) : vertices;
            if (max > next) polygon = clip(polygon, next, false);
            for (int i = 1; i + 1 < polygon.size(); i++) {
                output.add(new Triangle(triangle.material(), polygon.get(0), polygon.get(i), polygon.get(i + 1)));
            }
        }
    }

    private record Slice(EscalatorGeometry.Frame frame, Vec3 along, Vec3 sideChange, Vec3 upChange) { }

    private static final class Deformation {
        private final EscalatorGeometry.Path path;
        private final Vec3 origin;
        private final double base, height;
        private final boolean fixed, step;
        private final Map<Float, Slice> slices = new HashMap<>();
        private final Map<Vertex, Vertex> vertices = new IdentityHashMap<>();

        Deformation(EscalatorGeometry.Path path, Vec3 origin, double base, double length, boolean fixed, boolean step) {
            this.path = path;
            this.origin = origin;
            this.base = base;
            this.fixed = fixed;
            this.step = step;
            height = step ? path.sample(base + length / 2).center().y : 0;
        }

        private Slice slice(float z) {
            double d = fixed ? base : base + z;
            var frame = path.sample(d);
            double before = Math.max(0, d - 0.001);
            double after = Math.min(path.length(), d + 0.001);
            if (fixed || after <= before) return new Slice(frame, frame.forward(), Vec3.ZERO, Vec3.ZERO);
            var a = path.sample(before);
            var b = path.sample(after);
            double scale = 1 / (after - before);
            Vec3 advance = b.center().subtract(a.center());
            if (step) advance = new Vec3(advance.x, 0, advance.z);
            return new Slice(frame, advance.scale(scale), b.right().subtract(a.right()).scale(scale),
                    step ? Vec3.ZERO : b.up().subtract(a.up()).scale(scale));
        }

        Vertex transform(Vertex source, double heightScale) {
            if (heightScale != 1) return place(source, source.position.y() * heightScale);
            return vertices.computeIfAbsent(source, vertex -> place(vertex, vertex.position.y()));
        }

        private Vertex place(Vertex source, double y) {
            double x = source.position.x();
            float z = source.position.z();
            Slice slice = slices.computeIfAbsent(fixed ? 0F : z, this::slice);
            var frame = slice.frame();
            Vec3 point = fixed ? frame.offset(x, y).add(frame.forward().scale(z))
                    : step ? frame.upright(x, y, height) : frame.offset(x, y);
            Vec3 right = frame.right();
            Vec3 up = step ? UP : frame.up();
            Vec3 along = slice.along().add(slice.sideChange().scale(x)).add(slice.upChange().scale(y));
            Vec3 normal = up.cross(along).scale(source.normal.x())
                    .add(along.cross(right).scale(source.normal.y()))
                    .add(right.cross(up).scale(source.normal.z())).normalize();
            Vertex output = source.copy();
            output.position = vector(point.subtract(origin));
            output.normal = vector(normal);
            return output;
        }
    }

    static void append(RawModel out, Template template, EscalatorGeometry.Path path, Vec3 origin, double base,
                       double from, double to, boolean integratedEnds, boolean trimRisers, double[] seams) {
        append(out, template, path, origin, base, from, to, integratedEnds, trimRisers, seams, from, to);
    }

    static void append(RawModel out, Template template, EscalatorGeometry.Path path, Vec3 origin, double base,
                       double from, double to, boolean integratedEnds, boolean trimRisers, double[] seams,
                       double clipFrom, double clipTo) {
        boolean fixed = !integratedEnds && (template.part() == Part.START || template.part() == Part.END);
        boolean step = template.part() == Part.STEP;
        double pitch = template.length();
        double limit = clipTo - base;
        var deformation = new Deformation(path, origin, base, pitch, fixed, step);
        double nearDepth = 1, farDepth = 1;
        if (step && trimRisers) {
            double height = deformation.height;
            nearDepth = Math.max(0, height - path.sample(Math.max(from, base - pitch / 2)).center().y) * 2;
            farDepth = Math.max(0, height - path.sample(Math.min(to, base + pitch * 1.5)).center().y) * 2;
        }
        double localStart = template.part() == Part.END ? -pitch : 0;
        double localEnd = localStart + pitch;
        boolean linear = fixed || path.isAffine(Math.max(from, base + localStart), Math.min(to, base + localEnd));
        for (Triangle triangle : linear ? template.linear() : template.triangles()) {
            List<Vertex> polygon = triangle.vertices();
            double heightScale = 1;
            if (step && trimRisers) {
                if (terminal(triangle, 0)) heightScale = nearDepth;
                if (terminal(triangle, pitch)) heightScale = farDepth;
                if (heightScale < EPSILON) continue;
            }
            if (!fixed) {
                if (clipFrom > base || template.part() == Part.END) polygon = clip(polygon, clipFrom - base, true);
                if (limit < pitch) polygon = clip(polygon, limit, false);
            }
            if (polygon.size() < 3) continue;
            if (!fixed && !step) {
                double first = template.part() == Part.END ? -pitch : 0;
                for (double seam : seams) {
                    double local = seam - base;
                    if (local <= first + EPSILON || local >= first + pitch - EPSILON) continue;
                    boolean before = false, after = false;
                    for (Vertex vertex : polygon) {
                        before |= vertex.position.z() < local - EPSILON;
                        after |= vertex.position.z() > local + EPSILON;
                    }
                    if (before && after) {
                        emit(out, triangle.material(), clip(polygon, local, false), deformation, heightScale);
                        polygon = clip(polygon, local, true);
                    }
                }
            }
            emit(out, triangle.material(), polygon, deformation, heightScale);
        }
    }

    private static boolean terminal(Triangle triangle, double z) {
        return Math.abs(triangle.a().position.z() - z) < EPSILON
                && Math.abs(triangle.b().position.z() - z) < EPSILON
                && Math.abs(triangle.c().position.z() - z) < EPSILON;
    }

    static Template ramp(Template step) {
        return new Template(Part.RAMP, step.length(), rampTop(step.triangles()), rampTop(step.linear()));
    }

    private static List<Triangle> rampTop(List<Triangle> triangles) {
        return triangles.stream().filter(triangle ->
                point(triangle.b()).subtract(point(triangle.a())).cross(point(triangle.c()).subtract(point(triangle.a()))).y > EPSILON
                        && Math.abs(triangle.a().position.y() - triangle.b().position.y()) < EPSILON
                        && Math.abs(triangle.a().position.y() - triangle.c().position.y()) < EPSILON).toList();
    }

    private static void emit(RawModel out, MaterialProp material, List<Vertex> polygon,
                             Deformation deformation, double heightScale) {
        if (polygon.size() < 3) return;
        RawMesh mesh = out.meshList.computeIfAbsent(material, key -> new RawMesh(key.copy()));
        Vertex a = deformation.transform(polygon.get(0), heightScale);
        Vertex b = deformation.transform(polygon.get(1), heightScale);
        for (int i = 2; i < polygon.size(); i++) {
            Vertex c = deformation.transform(polygon.get(i), heightScale);
            addTriangle(mesh, a, b, c);
            b = c;
        }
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
        double bx = b.position.x() - a.position.x(), by = b.position.y() - a.position.y(), bz = b.position.z() - a.position.z();
        double cx = c.position.x() - a.position.x(), cy = c.position.y() - a.position.y(), cz = c.position.z() - a.position.z();
        double nx = by * cz - bz * cy, ny = bz * cx - bx * cz, nz = bx * cy - by * cx;
        if (nx * nx + ny * ny + nz * nz < 1e-14) return;
        int i = mesh.vertices.size();
        mesh.vertices.add(withNormal(a, nx, ny, nz));
        mesh.vertices.add(withNormal(b, nx, ny, nz));
        mesh.vertices.add(withNormal(c, nx, ny, nz));
        mesh.faces.add(new Face(new int[]{i, i + 1, i + 2}));
    }

    private static Vertex withNormal(Vertex source, double x, double y, double z) {
        if (source.normal.x() != 0 || source.normal.y() != 0 || source.normal.z() != 0) return source;
        var safe = source.copy();
        safe.normal = vector(new Vec3(x, y, z).normalize());
        return safe;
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
