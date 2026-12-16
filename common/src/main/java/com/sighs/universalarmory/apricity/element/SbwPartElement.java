package com.sighs.universalarmory.apricity.element;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.sighs.apricityui.element.MinecraftElement;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.render.Base;
import com.sighs.apricityui.render.Rect;
import com.sighs.universalarmory.gui.AttachmentWorkspace;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.*;

public final class SbwPartElement extends MinecraftElement {
    private record Vertex(Vector3f point, float u, float v) {}
    private record Face(Vertex[] vertices, float depth, int shade) {}
    private record Mesh(List<Face> faces, Vector3f center, float width, float height) {}
    private record Key(ResourceLocation model, String bone) {}
    private static final Map<Key, Mesh> CACHE = new HashMap<>();
    private static Object generation;
    private final Mesh mesh;
    private final ResourceLocation texture;

    private SbwPartElement(Document document, ResourceLocation id, Mesh mesh) {
        super(document, "SBWPART");
        this.mesh = mesh;
        texture = new ResourceLocation(id.getNamespace(), "textures/item/" + id.getPath() + ".png");
    }

    public static void append(Document document, Element row, AttachmentWorkspace.Variant slot, int value, String css) {
        var key = new Key(slot.model(), slot.bone(value));
        Mesh mesh = null;
        try {
            var models = (Map<?, ?>) Class.forName("software.bernie.geckolib.cache.GeckoLibCache").getMethod("getBakedModels").invoke(null);
            if (generation != models) {
                generation = models;
                CACHE.clear();
            }
            if (!CACHE.containsKey(key)) {
                Object model = models.get(new ResourceLocation(key.model.getNamespace(), "geo/" + key.model.getPath() + ".geo.json"));
                if (model != null) {
                    var root = (Optional<?>) model.getClass().getMethod("getBone", String.class).invoke(model, key.bone);
                    CACHE.put(key, root.isPresent() ? new Builder().build(root.get()) : null);
                }
            }
            mesh = CACHE.get(key);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            CACHE.put(key, null);
            LoggerFactory.getLogger(SbwPartElement.class).warn("Cannot load SBW preview {}", key, ex);
        }
        Element element;
        if (mesh == null) {
            element = Element.init(document.createElement("span"));
            element.setTextContent(value == 0 ? "原装" : "方案 " + value);
            element.setAttribute("style", "display:flex;align-items:center;justify-content:center;font-size:12px;");
        } else element = new SbwPartElement(document, key.model, mesh);
        element.setAttribute("class", css);
        row.append(element);
    }

    @Override public ItemStack getTooltipStack() { return ItemStack.EMPTY; }

    @Override public void drawPhase(PoseStack pose, Base.RenderPhase phase) {
        super.drawPhase(pose, phase);
        if (phase != Base.RenderPhase.BODY) return;
        var rect = Rect.of(this);
        var pos = rect.getContentPosition();
        var size = rect.getBodyRectSize();
        float w = (float) size.width(), h = (float) size.height();
        if (w <= 1 || h <= 1) return;
        float scale = .88f * Math.min(w / mesh.width, h / mesh.height);
        Base.commitDraws();
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        try {
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorTexShader);
            RenderSystem.setShaderTexture(0, texture);
            var buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR_TEX);
            for (var face : mesh.faces) for (var v : face.vertices) {
                float x = (float)pos.x + w * .5f + scale * (v.point.x - mesh.center.x);
                float y = (float)pos.y + h * .5f - scale * (v.point.y - mesh.center.y);
                buffer.vertex(pose.last().pose(), x, y, 0).color(face.shade, face.shade, face.shade, 255).uv(v.u, v.v).endVertex();
            }
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            if (cull) RenderSystem.enableCull();
            Base.beginRendering();
        }
    }

    private static final class Builder {
        private final PoseStack pose = new PoseStack();
        private final Vector3f min = new Vector3f(Float.POSITIVE_INFINITY), max = new Vector3f(Float.NEGATIVE_INFINITY);
        private final List<Face> faces = new ArrayList<>();
        private final Method prepare, pivot, rotate, unpivot;
        Builder() throws ReflectiveOperationException {
            String base = "software.bernie.geckolib.";
            var utils = Class.forName(base + "util.RenderUtils");
            var cube = Class.forName(base + "cache.object.GeoCube");
            prepare = utils.getMethod("prepMatrixForBone", PoseStack.class, Class.forName(base + "core.animatable.model.CoreGeoBone"));
            pivot = utils.getMethod("translateToPivotPoint", PoseStack.class, cube);
            rotate = utils.getMethod("rotateMatrixAroundCube", PoseStack.class, cube);
            unpivot = utils.getMethod("translateAwayFromPivotPoint", PoseStack.class, cube);
        }
        private static Object read(Object obj, String method) throws ReflectiveOperationException {
            return obj.getClass().getMethod(method).invoke(obj);
        }
        Mesh build(Object root) throws ReflectiveOperationException {
            pose.last().pose().rotateX(.24f).rotateY(-1.13f);
            collect(root);
            float width = max.x - min.x, height = max.y - min.y;
            if (!(width > 0 && height > 0)) return null;
            faces.sort(Comparator.comparingDouble(Face::depth));
            return new Mesh(faces, min.add(max).mul(.5f), width, height);
        }
        private void collect(Object bone) throws ReflectiveOperationException {
            pose.pushPose();
            prepare.invoke(null, pose, bone);
            for (Object cube : (List<?>)read(bone, "getCubes")) {
                pose.pushPose();
                pivot.invoke(null, pose, cube);
                rotate.invoke(null, pose, cube);
                unpivot.invoke(null, pose, cube);
                for (Object quad : (Object[])read(cube, "quads")) if (quad != null) face(quad);
                pose.popPose();
            }
            for (Object child : (List<?>)read(bone, "getChildBones")) collect(child);
            pose.popPose();
        }
        private void face(Object quad) throws ReflectiveOperationException {
            var transform = pose.last().pose();
            var normal = transform.transformDirection(new Vector3f((Vector3f)read(quad, "normal"))).normalize();
            if (normal.z < 0) return;
            var points = new Vertex[4];
            int index = 0;
            float depth = 0;
            for (Object v : (Object[])read(quad, "vertices")) {
                Vector3f p = transform.transformPosition(new Vector3f((Vector3f)read(v, "position")));
                min.min(p); max.max(p);
                depth += p.z;
                points[index++] = new Vertex(p, (float)read(v, "texU"), (float)read(v, "texV"));
            }
            int shade = Math.min(255, Math.round(185 + 55 * normal.y + 39 * normal.z - 20 * normal.x));
            faces.add(new Face(points, depth, shade));
        }
    }
}
