package dev.sekiromc.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.sekiromc.SekiroMC;
import dev.sekiromc.client.CombatVisuals;
import dev.sekiromc.combat.Action;
import dev.sekiromc.entity.Soldier;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Extract animation state on the client thread. Submitted draws only see a frozen pose. */
public final class CombatRig {
    private static final float FEET = 24.02f;
    private static final RenderStateDataKey<Frame> FRAME = RenderStateDataKey.create();
    private static final Identifier ARMOUR = Identifier.fromNamespaceAndPath("sekiromc", "textures/entity/soldier.png");
    private static final Identifier ARCHER = Identifier.fromNamespaceAndPath("sekiromc", "textures/entity/archer.png");

    private CombatRig() {}

    public static void register() {
        EntityRenderers.register(SekiroMC.SOLDIER, SoldierRenderer::new);
        EntityRenderers.register(SekiroMC.ARCHER, SoldierRenderer::new);
    }

    public static void extractPlayer(Player player, AvatarRenderState state, float partial) {
        if (!player.isInvisible() && CombatVisuals.active(player.getId())) {
            ((FabricRenderState) state).setData(FRAME, Frame.of(player, partial));
        }
    }

    public static boolean submitPlayer(AvatarRenderState state, PoseStack stack, SubmitNodeCollector collector) {
        Frame frame = ((FabricRenderState) state).getData(FRAME);
        if (frame == null) return false;
        boolean slim = state.skin.model() == PlayerModelType.SLIM;
        var skin = new FighterMesh.Skin(slim, state.showHat, state.showJacket, state.showRightSleeve,
                state.showLeftSleeve, state.showRightPants, state.showLeftPants);
        frame.submit(stack, collector, state.lightCoords, state.skin.body().texturePath(), skin);
        return true;
    }

    private record Frame(FighterMesh.Skeleton bones, float yaw, float size, int overlay, float fall, boolean kicked,
                         CombatVisuals.Pose archer) {
        static Frame of(LivingEntity entity, float partial) {
            float fall = entity.deathTime > 0 ? Math.min((entity.deathTime + partial) / 12f, 1) : 0;
            return new Frame(MotionClips.evaluate(entity, partial), entity.getYRot(partial),
                    entity.getScale() * .9375f / 16, OverlayTexture.pack(0f, entity.hurtTime > 0 || fall > 0), fall,
                    fall > 0 && CombatVisuals.pose(entity.getId(), partial).action() == Action.CAUGHT,
                    entity instanceof Soldier mob && mob.isBoss() ? CombatVisuals.pose(mob.getId(), partial) : null);
        }

        void submit(PoseStack stack, SubmitNodeCollector collector, int light, Identifier texture, FighterMesh.Skin skin) {
            stack.pushPose();
            stack.rotateDegrees(Axis.YP, 180 - yaw);
            if (fall > 0) stack.rotateDegrees(kicked ? Axis.XP : Axis.ZP, 90 * fall);
            stack.scale(-size, -size, size);
            stack.translate(0f, -FEET, 0f);
            // Both custom atlases reserve (63, 0) for the coloured equipment geometry.
            collector.submitCustomGeometry(stack, RenderTypes.entityCutout(archer == null ? texture : ARCHER),
                    (pose, vertices) -> {
                        var mesh = new FighterMesh(pose, vertices, light, overlay);
                        mesh.skin(bones, skin);
                        if (archer != null) mesh.bossGear(bones, archer.action(),
                                archer.progress() * archer.action().duration());
                        else if (skin == null) mesh.gear(bones, true);
                    });
            if (skin != null) collector.submitCustomGeometry(stack, RenderTypes.entityCutout(ARMOUR), (pose, vertices) ->
                    new FighterMesh(pose, vertices, light, overlay).gear(bones, false));
            stack.popPose();
        }
    }

    private static final class SoldierState extends EntityRenderState {
        int id;
        Frame frame;
    }

    /** Use the very same interpolated torso as the mesh, including recoil and kneeling. */
    public static Vec3 lockPoint(LevelRenderState level, int id) {
        for (var entity : level.entityRenderStates) {
            if (!(entity instanceof SoldierState soldier) || soldier.id != id || soldier.isInvisible) continue;
            Frame frame = soldier.frame;
            if (frame == null || frame.fall > 0) return null;
            Vector3f chest = frame.bones.body().transformPosition(0, -8.5f, 0, new Vector3f());
            chest.sub(0, FEET, 0).mul(-frame.size, -frame.size, frame.size)
                    .rotateY((float) Math.toRadians(180 - frame.yaw));
            return new Vec3(soldier.x + chest.x, soldier.y + chest.y, soldier.z + chest.z);
        }
        return null;
    }

    private static final class SoldierRenderer extends EntityRenderer<Soldier, SoldierState> {
        SoldierRenderer(EntityRendererProvider.Context context) {
            super(context);
            shadowRadius = .48f;
        }

        @Override
        public SoldierState createRenderState() {
            return new SoldierState();
        }

        @Override
        public void extractRenderState(Soldier soldier, SoldierState state, float partial) {
            super.extractRenderState(soldier, state, partial);
            state.id = soldier.getId();
            state.frame = Frame.of(soldier, partial);
        }

        @Override
        public void submit(SoldierState state, PoseStack stack, SubmitNodeCollector collector, CameraRenderState camera) {
            if (!state.isInvisible) state.frame.submit(stack, collector, state.lightCoords, ARMOUR, null);
            super.submit(state, stack, collector, camera);
        }
    }
}
