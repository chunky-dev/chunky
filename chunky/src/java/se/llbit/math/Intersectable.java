/* Copyright (c) 2014-2021 Jesper Öqvist <jesper@llbit.se>
 * Copyright (c) 2014-2021 Chunky contributors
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
package se.llbit.math;

import se.llbit.chunky.renderer.scene.Scene;

import java.util.Random;

/**
 * Anything which can intersect a ray in space.
 */
public interface Intersectable {
  /**
   * Find closest intersection between the ray and this.
   *
   * @return {@code true} if there exists any intersection
   */
  boolean closestIntersection(Ray ray, IntersectionRecord intersectionRecord, Scene scene, Random random);

  default boolean closestIntersection(Ray ray, IntersectionRecord intersectionRecord, Scene scene) {
    return closestIntersection(ray, intersectionRecord, scene, null);
  }

  default boolean closestIntersection(Ray ray, IntersectionRecord intersectionRecord) {
    return closestIntersection(ray, intersectionRecord, null, null);
  }
}
