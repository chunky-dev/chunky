package se.llbit.chunky.renderer.scene;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CameraTest {
  /**
   * An infinite dof is saved as the string "Infinity". Loading it, for example from a camera preset, into a camera with
   * a finite dof must make the dof infinite.
   */
  @Test
  void infiniteDofRoundTripsOverFiniteDof() {
    Camera saved = new Scene().camera();
    saved.setDof(Double.POSITIVE_INFINITY);

    Camera loaded = new Scene().camera();
    loaded.setDof(8);
    loaded.importFromJson(saved.toJson());

    assertThat(loaded.getDof()).isEqualTo(Double.POSITIVE_INFINITY);
  }

  @Test
  void finiteDofRoundTrips() {
    Camera saved = new Scene().camera();
    saved.setDof(8);

    Camera loaded = new Scene().camera();
    loaded.importFromJson(saved.toJson());

    assertThat(loaded.getDof()).isEqualTo(8);
  }
}
