package com.portingdeadmods.cable_facades.client.render;

import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.portingdeadmods.cable_facades.CFConfig;
import com.portingdeadmods.cable_facades.compat.iris.IrisUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockModelLighter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.ARGB;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public final class FacadeChunkRenderer {

    private static final long FACADE_RENDER_SEED = 42L;
    private static final float ZFIGHTING_SCALE = 0.99995F;
    private static final float SCALE_UP_FACTOR = 1.0005F;

    private FacadeChunkRenderer() {}

    public static void renderFullBlock(AddSectionGeometryEvent.SectionRenderingContext ctx,
                                       BlockAndTintGetter level, BlockPos pos, BlockState facadeState,
                                       boolean transparent) {
        Minecraft mc = Minecraft.getInstance();
        BlockStateModelSet modelSet = mc.getModelManager().getBlockStateModelSet();
        BlockStateModel model = modelSet.get(facadeState);
        ModelBlockRenderer blockRenderer = ctx.getBlockRenderer();

        Block facadedBlock = level.getBlockState(pos).getBlock();
        float scale = computeScale(facadedBlock);

        float baseX = SectionPos.sectionRelative(pos.getX());
        float baseY = SectionPos.sectionRelative(pos.getY());
        float baseZ = SectionPos.sectionRelative(pos.getZ());

        IrisAwareBufferLookup bufferLookup = new IrisAwareBufferLookup(ctx, facadeState, pos, transparent);
        AoSplitter ao = AoSplitter.of(level, pos, facadeState, model, facadeState.getSeed(pos));
        BlockQuadOutput output = scale == 1.0F && ao == null
                ? plainOutput(bufferLookup)
                : scalingOutput(bufferLookup, scale, ao);

        blockRenderer.tesselateBlock(output, baseX, baseY, baseZ, level, pos, facadeState, model, facadeState.getSeed(pos));
    }

    public static void renderDirectional(AddSectionGeometryEvent.SectionRenderingContext ctx,
                                         BlockAndTintGetter level, BlockPos pos, Direction face, BlockState facadeState,
                                         boolean transparent) {
        Minecraft mc = Minecraft.getInstance();
        BlockStateModelSet modelSet = mc.getModelManager().getBlockStateModelSet();
        BlockStateModel model = modelSet.get(facadeState);
        ModelBlockRenderer blockRenderer = new ModelBlockRenderer(mc.options.ambientOcclusion().get(), false, mc.getBlockColors());

        Block facadedBlock = level.getBlockState(pos).getBlock();
        float scale = computeScale(facadedBlock);

        float baseX = SectionPos.sectionRelative(pos.getX());
        float baseY = SectionPos.sectionRelative(pos.getY());
        float baseZ = SectionPos.sectionRelative(pos.getZ());

        IrisAwareBufferLookup bufferLookup = new IrisAwareBufferLookup(ctx, facadeState, pos, transparent);
        AoSplitter ao = AoSplitter.of(level, pos, facadeState, model, facadeState.getSeed(pos));
        BlockQuadOutput output = slicingOutput(bufferLookup, face, scale, ao);
        blockRenderer.tesselateBlock(output, baseX, baseY, baseZ, level, pos, facadeState, model, facadeState.getSeed(pos));
    }

    private static float computeScale(Block facadedBlock) {
        float scale = 1.0F;
        if (CFConfig.canPatchZFighting(facadedBlock)) {
            scale *= ZFIGHTING_SCALE;
        }
        if (CFConfig.isScaleUpBlock(facadedBlock)) {
            scale *= SCALE_UP_FACTOR;
        }
        return scale;
    }

    private static BlockQuadOutput plainOutput(Function<ChunkSectionLayer, VertexConsumer> bufferLookup) {
        return (x, y, z, quad, instance) -> {
            VertexConsumer buffer = bufferLookup.apply(quad.materialInfo().layer());
            buffer.putBlockBakedQuad(x, y, z, quad, instance);
        };
    }

    private static BlockQuadOutput scalingOutput(Function<ChunkSectionLayer, VertexConsumer> bufferLookup, float scale,
                                                 AoSplitter ao) {
        return (x, y, z, quad, instance) -> {
            VertexConsumer buffer = bufferLookup.apply(quad.materialInfo().layer());
            emitScaledQuad(buffer, x, y, z, quad, instance, scale, ao == null ? null : ao.aoFor(buffer, quad));
        };
    }

    private static BlockQuadOutput slicingOutput(Function<ChunkSectionLayer, VertexConsumer> bufferLookup,
                                                 Direction face, float scale, AoSplitter ao) {
        return (x, y, z, quad, instance) -> {
            BakedQuad slicedQuad = CoverQuadRenderer.sliceQuad(quad, face);
            VertexConsumer buffer = bufferLookup.apply(slicedQuad.materialInfo().layer());
            // AO from the unsliced quad: that is what the renderer lit the instance with
            float[] vertexAo = ao == null ? null : ao.aoFor(buffer, quad);
            if (scale == 1.0F && vertexAo == null) {
                buffer.putBlockBakedQuad(x, y, z, slicedQuad, instance);
            } else {
                emitScaledQuad(buffer, x, y, z, slicedQuad, instance, scale, vertexAo);
            }
        };
    }

    /**
     * @param vertexAo per-vertex ambient occlusion to carry separately from the colour (see
     *                 {@link AoSplitter}), or null to emit the instance's colours as they are
     */
    private static void emitScaledQuad(VertexConsumer buffer, float x, float y, float z,
                                       BakedQuad quad, QuadInstance instance, float scale, float[] vertexAo) {
        Vector3fc normal = quad.direction().getUnitVec3f();
        int lightEmission = quad.materialInfo().lightEmission();
        for (int vertex = 0; vertex < 4; vertex++) {
            Vector3fc pos = quad.position(vertex);
            float vx = (pos.x() - 0.5F) * scale + 0.5F;
            float vy = (pos.y() - 0.5F) * scale + 0.5F;
            float vz = (pos.z() - 0.5F) * scale + 0.5F;
            long packedUv = quad.packedUV(vertex);
            if (vertexAo != null) {
                float ao = vertexAo[vertex];
                // AO must be set between addVertex and the other attributes: Sodium resets it in
                // addVertex and may finish (and encode) the vertex on the last attribute
                buffer.addVertex(vx + x, vy + y, vz + z);
                IrisUtil.setCurrentVertexAo(buffer, ao);
                buffer.setColor(AoSplitter.removeAo(instance.getColor(vertex), ao))
                        .setUv(UVPair.unpackU(packedUv), UVPair.unpackV(packedUv))
                        .setOverlay(instance.overlayCoords())
                        .setLight(instance.getLightCoordsWithEmission(vertex, lightEmission))
                        .setNormal(normal.x(), normal.y(), normal.z());
                continue;
            }
            buffer.addVertex(
                    vx + x, vy + y, vz + z,
                    instance.getColor(vertex),
                    UVPair.unpackU(packedUv),
                    UVPair.unpackV(packedUv),
                    instance.overlayCoords(),
                    instance.getLightCoordsWithEmission(vertex, lightEmission),
                    normal.x(), normal.y(), normal.z()
            );
        }
    }

    /**
     * Splits vanilla's ambient occlusion back out of a facade's vertex colours, for shader packs
     * that take AO in its own channel (Iris' separateAo, e.g. Complementary).
     * <p>
     * Facades are lit by vanilla's {@link ModelBlockRenderer}, which multiplies AO into the colour,
     * then go into Sodium's chunk buffer, whose vertices start with AO 1 (none). With separateAo,
     * Iris hands the shader that AO in the vertex alpha, so it saw every facade as unoccluded and
     * shaded it differently from the real blocks around it (brighter, and unoccluded reflections).
     * This recomputes the same AO with vanilla's {@link BlockModelLighter}, divides it out of the
     * colour and puts it in the vertex's own AO value, as Sodium does for ordinary blocks.
     */
    private static final class AoSplitter {
        private static final float MIN_AO = 1.0E-3F;

        private final BlockAndTintGetter level;
        private final BlockPos pos;
        private final BlockState state;
        private final BlockModelLighter lighter = new BlockModelLighter();
        private final QuadInstance scratch = new QuadInstance();
        private final float[] ao = new float[4];

        private AoSplitter(BlockAndTintGetter level, BlockPos pos, BlockState state) {
            this.level = level;
            this.pos = pos;
            this.state = state;
        }

        /** Null when shaders are off or the renderer won't use smooth lighting for this block. */
        static AoSplitter of(BlockAndTintGetter level, BlockPos pos, BlockState state, BlockStateModel model, long seed) {
            if (!IrisUtil.areShadersEnabled() || !rendererUsesAo(state, model, seed)) {
                return null;
            }
            return new AoSplitter(level, pos, state);
        }

        // Mirrors ModelBlockRenderer.tesselateBlock's choice between smooth and flat lighting
        private static boolean rendererUsesAo(BlockState state, BlockStateModel model, long seed) {
            if (!Minecraft.getInstance().options.ambientOcclusion().get() || state.getLightEmission() != 0) {
                return false;
            }
            List<BlockStateModelPart> parts = new ArrayList<>();
            model.collectParts(RandomSource.create(seed), parts);
            return !parts.isEmpty() && parts.getFirst().useAmbientOcclusion();
        }

        /** The quad's per-vertex AO, or null if this buffer can't carry it separately. */
        float[] aoFor(VertexConsumer buffer, BakedQuad quad) {
            if (!IrisUtil.canSeparateAo(buffer)) {
                return null;
            }
            // The same call the renderer made: the colour is grey AO brightness times the face's shade
            lighter.prepareQuadAmbientOcclusion(level, state, pos, quad, scratch);
            CardinalLighting lighting = level.cardinalLighting();
            float shade = quad.materialInfo().shade() ? lighting.byFace(quad.direction()) : lighting.up();
            for (int vertex = 0; vertex < 4; vertex++) {
                float brightness = ARGB.red(scratch.getColor(vertex)) / 255.0F;
                ao[vertex] = shade > 0.0F ? Math.min(1.0F, brightness / shade) : 1.0F;
            }
            return ao;
        }

        static int removeAo(int color, float ao) {
            if (ao < MIN_AO || ao >= 1.0F) {
                return color;
            }
            return ARGB.color(ARGB.alpha(color),
                    Math.min(255, Math.round(ARGB.red(color) / ao)),
                    Math.min(255, Math.round(ARGB.green(color) / ao)),
                    Math.min(255, Math.round(ARGB.blue(color) / ao)));
        }
    }

    private static final class IrisAwareBufferLookup implements Function<ChunkSectionLayer, VertexConsumer> {
        private final AddSectionGeometryEvent.SectionRenderingContext ctx;
        private final BlockState facadeState;
        private final BlockPos pos;
        private final Map<ChunkSectionLayer, VertexConsumer> buffers;
        private final boolean transparent;

        IrisAwareBufferLookup(AddSectionGeometryEvent.SectionRenderingContext ctx, BlockState facadeState, BlockPos pos, boolean transparent) {
            this.ctx = ctx;
            this.facadeState = facadeState;
            this.pos = pos;
            this.transparent = transparent;
            this.buffers = new EnumMap<>(ChunkSectionLayer.class);
        }

        @Override
        public VertexConsumer apply(ChunkSectionLayer layer) {
            ChunkSectionLayer effectiveLayer = transparent ? ChunkSectionLayer.TRANSLUCENT : layer;
            VertexConsumer cached = buffers.get(effectiveLayer);
            if (cached != null) {
                return cached;
            }

            VertexConsumer buffer = ctx.getOrCreateChunkBuffer(effectiveLayer);
            if (transparent) {
                buffer = IrisUtil.wrapAlpha(buffer);
            }
            buffer = IrisUtil.wrapBlockTagging(buffer, facadeState, pos);
            buffers.put(effectiveLayer, buffer);
            return buffer;
        }
    }
}
