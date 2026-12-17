package com.portingdeadmods.cable_facades.compat.iris;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.portingdeadmods.cable_facades.CFMain;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.pipeline.VertexConsumerWrapper;

public final class IrisUtil {
    private static final int ALPHA_MASK = 0x88FFFFFF;

    private IrisUtil() {
    }

    public static boolean areShadersEnabled() {
        return CFMain.isIrisLoaded() && IrisLoadedCompat.areShadersEnabled();
    }

    public static VertexConsumer wrapAlpha(VertexConsumer consumer) {
        return CFMain.isIrisLoaded() ? IrisLoadedCompat.wrapAlpha(consumer) : new AlphaWrapper(consumer);
    }

    public static VertexConsumer wrapBlockTagging(VertexConsumer consumer, BlockState state, BlockPos pos) {
        if (!areShadersEnabled()) return consumer;
        int blockId = IrisLoadedCompat.blockIdFor(state);
        if (blockId == -1) return consumer;
        return new TaggingVertexConsumer(consumer, blockId, (byte) state.getLightEmission(), pos);
    }

    /** Whether facade quads going to this buffer should carry AO separately from their colour. */
    public static boolean canSeparateAo(VertexConsumer buffer) {
        return areShadersEnabled() && IrisLoadedCompat.canSeparateAo(buffer);
    }

    /** Call right after buffer.addVertex(x, y, z), before the vertex's other attributes. */
    public static void setCurrentVertexAo(VertexConsumer buffer, float ao) {
        if (CFMain.isIrisLoaded()) {
            IrisLoadedCompat.setCurrentVertexAo(buffer, ao);
        }
    }

    private static final class AlphaWrapper extends VertexConsumerWrapper {
        private AlphaWrapper(VertexConsumer consumer) {
            super(consumer);
        }

        @Override
        public VertexConsumer setColor(int color) {
            super.setColor(color & ALPHA_MASK);
            return this;
        }
    }
}
