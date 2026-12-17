package com.portingdeadmods.cable_facades.compat.iris;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.portingdeadmods.cable_facades.mixins.sodium.ChunkVertexConsumerAccessor;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.buffers.ChunkVertexConsumer;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import net.irisshaders.iris.api.v0.IrisApi;
import net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings;
import net.irisshaders.iris.vertices.sodium.terrain.ChunkVertexExtension;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;

final class IrisLoadedCompat {
    private IrisLoadedCompat() {
    }

    static boolean areShadersEnabled() {
        return IrisApi.getInstance().isShaderPackInUse();
    }

    static VertexConsumer wrapAlpha(VertexConsumer consumer) {
        return new AlphaWrapperIris(consumer);
    }

    static int blockIdFor(BlockState state) {
        var ids = WorldRenderingSettings.INSTANCE.getBlockStateIds();
        return ids == null ? -1 : ids.getInt(state);
    }

    static void tagCurrentVertex(VertexConsumer buffer, int blockId, byte lightEmission, BlockPos pos) {
        if (blockId == -1) return;
        ChunkVertexConsumer raw = unwrap(buffer);
        if (raw == null) return;
        ChunkVertexConsumerAccessor accessor = (ChunkVertexConsumerAccessor) raw;
        ChunkVertexEncoder.Vertex[] vertices = accessor.cableFacades$getVertices();
        int index = accessor.cableFacades$getVertexIndex();
        if (index < 0 || index >= vertices.length) return;
        ((ChunkVertexExtension) vertices[index]).iris$setData(
                lightEmission,
                (byte) 0,
                blockId,
                SectionPos.sectionRelative(pos.getX()),
                SectionPos.sectionRelative(pos.getY()),
                SectionPos.sectionRelative(pos.getZ())
        );
    }

    /**
     * True when the shader pack wants ambient occlusion in its own channel (separateAo) and
     * this buffer is a Sodium chunk buffer, which carries a per-vertex AO value for it.
     */
    static boolean canSeparateAo(VertexConsumer buffer) {
        return WorldRenderingSettings.INSTANCE.shouldUseSeparateAo() && unwrap(buffer) != null;
    }

    /**
     * Sets the AO of the vertex just started with addVertex(x, y, z). Sodium's addVertex resets
     * it to 1 (none), and only its own block renderer fills it in; with separateAo, Iris writes it
     * to the vertex alpha the shader reads as AO.
     */
    static void setCurrentVertexAo(VertexConsumer buffer, float ao) {
        ChunkVertexConsumer raw = unwrap(buffer);
        if (raw == null) return;
        ChunkVertexConsumerAccessor accessor = (ChunkVertexConsumerAccessor) raw;
        ChunkVertexEncoder.Vertex[] vertices = accessor.cableFacades$getVertices();
        int index = accessor.cableFacades$getVertexIndex();
        if (index < 0 || index >= vertices.length) return;
        vertices[index].ao = ao;
    }

    private static ChunkVertexConsumer unwrap(VertexConsumer buffer) {
        VertexConsumer current = buffer;
        if (current instanceof TaggingVertexConsumer tagging) {
            current = tagging.delegate();
        }
        if (current instanceof AlphaWrapperIris alpha) {
            current = alpha.delegate();
        }
        return current instanceof ChunkVertexConsumer cvc ? cvc : null;
    }
}
