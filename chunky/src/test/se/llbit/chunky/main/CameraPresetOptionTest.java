/* Copyright (c) 2026 Chunky contributors
 *
 * This file is part of Chunky.
 *
 * Chunky is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Chunky is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * You should have received a copy of the GNU General Public License
 * along with Chunky.  If not, see <http://www.gnu.org/licenses/>.
 */
package se.llbit.chunky.main;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import se.llbit.chunky.renderer.scene.Scene;
import se.llbit.log.Level;
import se.llbit.log.Log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

public class CameraPresetOptionTest {
  private Scene scene;
  private HeadlessErrorTrackingLogger logger;

  @BeforeEach
  public void setUp() {
    scene = new Scene();
    scene.camera().setFoV(40);
    scene.saveCameraPreset("first");
    scene.camera().setFoV(80);
    scene.saveCameraPreset("second");
    scene.camera().setFoV(60);

    HeadlessErrorTrackingLogger logger = new HeadlessErrorTrackingLogger();
    Log.setReceiver(logger, Level.ERROR);
    this.logger = logger;
  }

  @Test
  public void testCameraByName() {
    Chunky.loadCameraPreset(scene, "second");

    assertEquals(0, logger.getNumErrors());
    assertEquals(80, scene.camera().getFov());
  }

  @Test
  public void testUnknownCameraName() {
    Chunky.loadCameraPreset(scene, "third");

    assertNotEquals(0, logger.getNumErrors());
    assertEquals(60, scene.camera().getFov());
  }
}
