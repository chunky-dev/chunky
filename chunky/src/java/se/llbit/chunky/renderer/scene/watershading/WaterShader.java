/* Copyright (c) 2012-2021 Chunky contributors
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
package se.llbit.chunky.renderer.scene.watershading;

import se.llbit.math.IntersectionRecord;
import se.llbit.math.Ray;
import se.llbit.math.Vector3;
import se.llbit.util.Configurable;
import se.llbit.util.HasControls;

public interface WaterShader extends Configurable, HasControls {
  Vector3 doWaterShading(double posX, double posY, double posZ, IntersectionRecord intersectionRecord, double animationTime);

  void set(WaterShader other);
}
