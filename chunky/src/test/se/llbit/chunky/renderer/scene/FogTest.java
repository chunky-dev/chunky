package se.llbit.chunky.renderer.scene;

import java.util.Random;
import org.junit.jupiter.api.Test;
import se.llbit.math.Ray;
import se.llbit.math.Vector3;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FogTest {
  @Test
  void samplesStayOnTheRayOutsideAThinLayer() {
    Scene scene = new Scene();
    Fog fog = new Fog(scene);
    fog.mode = FogMode.LAYERED;
    fog.getFogLayers().add(new FogLayer(64, 0.01, 1, scene));
    Random random = new Random(42);
    Ray ray = new Ray();

    ray.o.y = 80;
    ray.d.y = 1;
    double sky = fog.sampleSkyScatterOffset(scene, ray, random);

    ray.o.y = 20;
    ray.d.y = -1;
    double ground = fog.sampleGroundScatterOffset(ray, new Vector3(0, 40, 0), random);

    ray.o.y = 80;
    ray.d.y = 1;
    double crossing = fog.sampleGroundScatterOffset(ray, new Vector3(0, 40, 0), random);
    assertAll(
        () -> assertTrue(sky >= 0 && sky <= scene.yMax - 80, "Sky offset " + sky),
        () -> assertTrue(ground >= 0 && ground <= 20, "Ground offset " + ground),
        () -> assertTrue(crossing > 23 && crossing < 25, "Crossing offset " + crossing));
  }
}
