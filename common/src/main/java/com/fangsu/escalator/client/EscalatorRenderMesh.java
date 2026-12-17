package com.fangsu.escalator.client;

import com.fangsu.render.sowcer.batch.MaterialProp;
import com.fangsu.render.sowcer.model.Mesh;
import com.fangsu.render.sowcer.model.VertArrays;
import com.fangsu.render.sowcer.object.IndexBuf;
import com.fangsu.render.sowcer.object.VertArray;
import com.fangsu.render.sowcer.object.VertBuf;
import com.fangsu.render.sowcer.util.GlStateTracker;
import com.fangsu.render.sowcer.util.OffHeapAllocator;
import com.fangsu.render.sowcerext.model.RawMesh;
import com.fangsu.render.sowcerext.model.RawModel;
import com.fangsu.render.sowcerext.reuse.ModelManager;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL33;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class EscalatorRenderMesh {
    record Batch(MaterialProp material, byte[] vertices, byte[] indices, int faces) { }
    record Prepared(List<Batch> opaque, RawModel streamed) { }

    private EscalatorRenderMesh() { }

    static Prepared prepare(RawModel source, boolean buffered) {
        source.prepareForUpload();
        if (!buffered) return new Prepared(List.of(), source);
        List<Batch> opaque = new ArrayList<>();
        RawModel streamed = new RawModel();
        for (var entry : source.meshList.entrySet()) {
            if (isBuffered(entry.getKey()) && !entry.getValue().faces.isEmpty()) opaque.add(pack(entry.getValue()));
            else streamed.meshList.put(entry.getKey(), entry.getValue());
        }
        return new Prepared(List.copyOf(opaque), streamed);
    }

    private static boolean isBuffered(MaterialProp material) {
        return !material.translucent && material.writeDepthBuf && !material.billboard && !material.cutoutHack
                && material.normalTexture == null && material.attrState.lightmapUV == null
                && (material.attrState.color == null || material.attrState.color == 0xFFFFFFFF)
                && "rendertype_entity_cutout".equals(material.shaderName);
    }

    private static Batch pack(RawMesh mesh) {
        // Same layout as ModelManager.DEFAULT_MAPPING: position, UV, signed normal and padding.
        var vertices = ByteBuffer.allocate(mesh.vertices.size() * ModelManager.DEFAULT_MAPPING.strideVertex)
                .order(ByteOrder.nativeOrder());
        for (var vertex : mesh.vertices) {
            var p = vertex.position;
            var n = vertex.normal;
            vertices.putFloat(p.x()).putFloat(p.y()).putFloat(p.z()).putFloat(vertex.u).putFloat(vertex.v);
            vertices.put((byte) (n.x() * 127)).put((byte) (n.y() * 127)).put((byte) (n.z() * 127)).put((byte) 0);
        }
        var indices = ByteBuffer.allocate(mesh.faces.size() * 3 * Integer.BYTES).order(ByteOrder.nativeOrder());
        for (var face : mesh.faces) {
            for (int index : face.vertices) indices.putInt(index);
        }
        return new Batch(mesh.materialProp, vertices.array(), indices.array(), mesh.faces.size());
    }

    static final class Buffers implements AutoCloseable {
        private record Surface(Mesh mesh, VertArray array) implements AutoCloseable {
            @Override public void close() {
                array.close();
                mesh.close();
            }
        }

        private final Map<MaterialProp, Surface> materials = new HashMap<>();
        final VertArrays arrays = new VertArrays();

        void upload(List<Batch> batches, boolean moving) {
            int usage = moving ? VertBuf.USAGE_STREAM_DRAW : VertBuf.USAGE_STATIC_DRAW;
            arrays.meshList.clear();
            boolean capture = !GlStateTracker.isStateProtected;
            boolean cull = capture && GL33.glIsEnabled(GL33.GL_CULL_FACE);
            boolean depthMask = capture && GL33.glGetBoolean(GL33.GL_DEPTH_WRITEMASK);
            if (capture) GlStateTracker.capture();
            try {
                for (Batch batch : batches) {
                    Surface surface = materials.computeIfAbsent(batch.material(), Buffers::surface);
                    upload(surface.mesh().vertBuf, batch.vertices(), usage);
                    upload(surface.mesh().indexBuf, batch.indices(), usage);
                    surface.mesh().indexBuf.setFaceCount(batch.faces());
                    arrays.meshList.add(surface.array());
                }
            } finally {
                if (capture) {
                    GlStateTracker.restore();
                    if (!cull) RenderSystem.disableCull();
                    RenderSystem.depthMask(depthMask);
                }
            }
        }

        private static Surface surface(MaterialProp material) {
            var mesh = new Mesh(new VertBuf(), new IndexBuf(0, GL33.GL_UNSIGNED_INT), material);
            var array = new VertArray();
            try {
                array.create(mesh, ModelManager.DEFAULT_MAPPING, null);
                return new Surface(mesh, array);
            } catch (RuntimeException error) {
                array.close();
                mesh.close();
                throw error;
            }
        }

        private static void upload(VertBuf target, byte[] data, int usage) {
            var buffer = OffHeapAllocator.allocate(data.length);
            try {
                buffer.put(data);
                target.upload(buffer, usage);
            } finally {
                OffHeapAllocator.free(buffer);
            }
        }

        @Override public void close() {
            materials.values().forEach(Surface::close);
            materials.clear();
            arrays.meshList.clear();
        }
    }
}
