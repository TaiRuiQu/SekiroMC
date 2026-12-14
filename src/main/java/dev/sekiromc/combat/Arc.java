package dev.sekiromc.combat;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;

/** Local (right, up, forward) segments sampled from the exact same rig as the client. */
final class Arc {
    private static final Map<String, double[][]> CLIPS = load("arcs");
    private static final Map<String, double[][]> BOSS = load("boss_arcs");

    private static Map<String, double[][]> load(String name) {
        try (var stream = Objects.requireNonNull(Arc.class.getResourceAsStream("/assets/sekiromc/" + name + ".json"));
             var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return new Gson().fromJson(reader, new TypeToken<Map<String, double[][]>>() {});
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load combat samples", e);
        }
    }

    static boolean touches(LivingEntity actor, LivingEntity target, Action move) {
        return touches(actor, target, move, 0);
    }

    static boolean touches(LivingEntity actor, LivingEntity target, Action move, int hit) {
        var box = target.getBoundingBox().inflate(.11);
        Vec3 front = Vec3.directionFromRotation(0, actor.getYRot());
        Vec3 right = new Vec3(-front.z, 0, front.x);
        Vec3 origin = actor.position();
        // The trace is baked in model space. Apply the same entity scale as CombatRig,
        // including the grip position and height, only once around the feet.
        double scale = actor.getScale();
        front = front.scale(scale);
        right = right.scale(scale);
        for (double[] sample : (move.bossClip() ? BOSS : CLIPS).get(move.traceKey(hit))) {
            Vec3 a = origin.add(right.scale(sample[0])).add(0, sample[1] * scale, 0).add(front.scale(sample[2]));
            Vec3 b = origin.add(right.scale(sample[3])).add(0, sample[4] * scale, 0).add(front.scale(sample[5]));
            if (box.contains(a) || box.contains(b) || box.clip(a, b).isPresent()) return true;
        }
        return false;
    }
}
