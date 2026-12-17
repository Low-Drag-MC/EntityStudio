package com.lowdragmc.entitystudio.core.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.physics.gen.QuickHull;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The crosshair's outline on a buildable collider is the piece of the collider in the cell.
 *
 * <p>Turned boxes and hulls are checked against the piece worked out another way: the solid as its planes and the
 * cell's six, every two planes' line clipped by all the others — every edge of the piece, by brute force. Both ways
 * round, and by length, so a line drawn twice (darker) or a missing one is red.
 */
class CellOutlineTest {

    private static final Quaternionf NO_TURN = new Quaternionf();

    @Test
    void aBoxFillingTheCellIsTheCellsTwelveEdgesOnce() {
        float[] rows = CellOutline.of(EsShape.box(0.5f, 0.5f, 0.5f), 0.5, 0.5, 0.5, NO_TURN, null);
        assertCellEdges(rows);
    }

    @Test
    void aBoxBeyondTheCellOnEverySideIsTheCell() {
        float[] rows = CellOutline.of(EsShape.box(3f, 3f, 3f), 0.5, 0.5, 0.5, NO_TURN, null);
        assertCellEdges(rows);
    }

    @Test
    void aTuftInsideTheCellIsItsOwnBox() {
        EsShape tuft = EsShape.box(0.15f, 0.2f, 0.15f);
        float[] rows = CellOutline.of(tuft, 0.5, 0.2, 0.5, NO_TURN, null);
        assertNotNull(rows);
        List<double[]> expected = new ArrayList<>();
        for (float[] edge : ShapeOutline.edges(tuft)) {
            expected.add(new double[] {
                edge[0] + 0.5, edge[1] + 0.2, edge[2] + 0.5, edge[3] + 0.5, edge[4] + 0.2, edge[5] + 0.5
            });
        }
        assertSameLines(expected, rows(rows), "a tuft");
        assertEquals(12, rows.length / 6, "each edge once");
    }

    @Test
    void aBoxsCornerInTheCellIsTheCornersCube() {
        float[] rows = CellOutline.of(EsShape.box(2f, 2f, 2f), 2.3, 2.3, 2.3, NO_TURN, null);
        assertNotNull(rows);
        assertEquals(12, rows.length / 6);
        assertEquals(12 * 0.7, length(rows(rows)), 1e-4);
        for (double[] row : rows(rows)) {
            for (int k = 0; k < 6; k++) {
                assertTrue(row[k] >= 0.3 - 1e-5, "inside the corner: " + str(row));
            }
        }
    }

    @Test
    void turnedBoxesAreTheirPieceOfTheCell() {
        Random random = new Random(83);
        int pieces = 0;
        for (int trial = 0; trial < 400; trial++) {
            Vector3f half = new Vector3f(
                    0.05f + random.nextFloat() * 1.2f,
                    0.05f + random.nextFloat() * 1.2f,
                    0.05f + random.nextFloat() * 1.2f);
            Quaternionf turn = randomTurn(random);
            double x = -1 + random.nextDouble() * 3, y = -1 + random.nextDouble() * 3, z = -1 + random.nextDouble() * 3;
            float[] rows = CellOutline.of(EsShape.box(half.x, half.y, half.z), x, y, z, turn, null);
            assertNotNull(rows);
            List<double[]> planes = cellPlanes();
            for (int axis = 0; axis < 3; axis++) {
                for (int sign = -1; sign <= 1; sign += 2) {
                    Vector3f n = turn.transform(
                            new Vector3f(axis == 0 ? sign : 0, axis == 1 ? sign : 0, axis == 2 ? sign : 0));
                    double extent = axis == 0 ? half.x : axis == 1 ? half.y : half.z;
                    planes.add(new double[] {n.x, n.y, n.z, n.x * x + n.y * y + n.z * z + extent});
                }
            }
            List<double[]> expected = brute(planes);
            assertSameLines(expected, rows(rows), "box " + trial);
            pieces += expected.isEmpty() ? 0 : 1;
        }
        assertTrue(pieces > 100, "most trials reach the cell: " + pieces);
    }

    @Test
    void turnedHullsAreTheirPieceOfTheCell() {
        Random random = new Random(84);
        int pieces = 0;
        for (int trial = 0; trial < 200; trial++) {
            QuickHull.Hull hull = randomHull(random, 0.2f + random.nextFloat());
            Quaternionf turn = randomTurn(random);
            double x = -0.5 + random.nextDouble() * 2,
                    y = -0.5 + random.nextDouble() * 2,
                    z = -0.5 + random.nextDouble() * 2;
            float[] rows = CellOutline.of(EsShape.convex(hull.vertices(), hull.triangles()), x, y, z, turn, null);
            assertNotNull(rows);
            List<double[]> expected = brute(hullPlanes(hull, turn, x, y, z));
            assertSameLines(expected, rows(rows), "hull " + trial);
            pieces += expected.isEmpty() ? 0 : 1;
        }
        assertTrue(pieces > 50, "most trials reach the cell: " + pieces);
    }

    @Test
    void aClosedMeshIsItsPieceBarTheCellsOwnEdges() {
        Random random = new Random(85);
        for (int trial = 0; trial < 200; trial++) {
            QuickHull.Hull hull = randomHull(random, 0.3f + random.nextFloat());
            Vector3f scale =
                    new Vector3f(0.5f + random.nextFloat(), 0.5f + random.nextFloat(), 0.5f + random.nextFloat());
            Quaternionf turn = randomTurn(random);
            double x = -0.5 + random.nextDouble() * 2,
                    y = -0.5 + random.nextDouble() * 2,
                    z = -0.5 + random.nextDouble() * 2;
            EsShape mesh = meshShape(hull.vertices(), hull.triangles());
            mesh.meshScale.set(scale);
            float[] rows = CellOutline.of(mesh, x, y, z, turn, null);
            assertNotNull(rows);
            float[] stretched = hull.vertices().clone();
            for (int i = 0; i < stretched.length; i += 3) {
                stretched[i] *= scale.x;
                stretched[i + 1] *= scale.y;
                stretched[i + 2] *= scale.z;
            }
            List<double[]> expected = new ArrayList<>();
            for (double[] edge : brute(hullPlanes(new QuickHull.Hull(stretched, hull.triangles()), turn, x, y, z))) {
                // which side of a mesh is inside is not known, so a mesh does not draw the cell's own edges
                if (!onTwoSides(edge)) {
                    expected.add(edge);
                }
            }
            assertSameLines(expected, rows(rows), "mesh " + trial);
        }
    }

    @Test
    void aSheetAcrossTheCellIsASquare() {
        EsShape sheet = meshShape(new float[] {-5, 0, -5, 5, 0, -5, 5, 0, 5, -5, 0, 5}, new int[] {0, 2, 1, 0, 3, 2});
        float[] rows = CellOutline.of(sheet, 0.5, 0.4, 0.5, NO_TURN, null);
        assertSquareAt(rows, 0.4);
    }

    @Test
    void aSheetOnTheGridIsASquareOnceWhereItsTrianglesMeetTheSides() {
        // one block quads whose edges lie on the cell's sides: the cut is along their edges, given by both triangles
        List<Float> positions = new ArrayList<>();
        List<Integer> indices = new ArrayList<>();
        for (int i = -3; i <= 4; i++) {
            for (int j = -3; j <= 4; j++) {
                positions.add((float) i);
                positions.add(0f);
                positions.add((float) j);
            }
        }
        for (int i = 0; i < 7; i++) {
            for (int j = 0; j < 7; j++) {
                int a = i * 8 + j, b = (i + 1) * 8 + j, c = (i + 1) * 8 + j + 1, d = i * 8 + j + 1;
                indices.addAll(List.of(a, d, c, a, c, b));
            }
        }
        EsShape sheet = meshShape(floats(positions), ints(indices));
        assertSquareAt(CellOutline.of(sheet, 0, 0.4, 0, NO_TURN, null), 0.4);
        // and lying on the cell's floor
        assertSquareAt(CellOutline.of(sheet, 0, 0, 0, NO_TURN, null), 0);
    }

    @Test
    void aSmallSheetInsideIsItsRim() {
        EsShape sheet = meshShape(
                new float[] {-0.2f, 0, -0.1f, 0.2f, 0, -0.1f, 0.2f, 0, 0.1f, -0.2f, 0, 0.1f},
                new int[] {0, 2, 1, 0, 3, 2});
        float[] rows = CellOutline.of(sheet, 0.5, 0.5, 0.5, NO_TURN, null);
        assertNotNull(rows);
        assertEquals(4, rows.length / 6, "the rim, not the diagonal between its triangles");
        assertEquals(2 * 0.4 + 2 * 0.2, length(rows(rows)), 1e-5);
    }

    @Test
    void aTreeFindsWhatGoingThroughAllFinds() {
        Random random = new Random(86);
        CollisionMesh terrain = terrain(random, 60);
        TriangleTree tree = TriangleTree.of(terrain);
        float[] p = terrain.positions();
        int[] tri = terrain.indices();
        for (int trial = 0; trial < 200; trial++) {
            float x0 = -2 + random.nextFloat() * 60,
                    y0 = -3 + random.nextFloat() * 6,
                    z0 = -2 + random.nextFloat() * 60;
            float x1 = x0 + random.nextFloat() * 3, y1 = y0 + random.nextFloat() * 3, z1 = z0 + random.nextFloat() * 3;
            Set<Integer> found = new HashSet<>();
            assertTrue(tree.query(x0, y0, z0, x1, y1, z1, found::add));
            Set<Integer> all = new HashSet<>();
            for (int t = 0; t < tri.length / 3; t++) {
                float lx = Float.MAX_VALUE, ly = lx, lz = lx, hx = -Float.MAX_VALUE, hy = hx, hz = hx;
                for (int k = 0; k < 3; k++) {
                    int v = tri[t * 3 + k] * 3;
                    lx = Math.min(lx, p[v]);
                    ly = Math.min(ly, p[v + 1]);
                    lz = Math.min(lz, p[v + 2]);
                    hx = Math.max(hx, p[v]);
                    hy = Math.max(hy, p[v + 1]);
                    hz = Math.max(hz, p[v + 2]);
                }
                if (hx >= x0 && lx <= x1 && hy >= y0 && ly <= y1 && hz >= z0 && lz <= z1) {
                    all.add(t);
                }
            }
            assertEquals(all, found, "box " + trial);
        }
        EsShape shape = new EsShape();
        shape.kind = EsShape.Kind.MESH;
        shape.collisionMesh = terrain;
        for (int trial = 0; trial < 100; trial++) {
            // and scaled, the cell looked for in the mesh's own space
            shape.meshScale.set(trial % 2 == 0 ? new Vector3f(1) : new Vector3f(1.5f, 0.7f, 1.2f));
            Quaternionf turn = randomTurn(random);
            double x = -random.nextDouble() * 40, y = -1 + random.nextDouble() * 2, z = -random.nextDouble() * 40;
            float[] scanned = CellOutline.of(shape, x, y, z, turn, null);
            float[] looked = CellOutline.of(shape, x, y, z, turn, tree);
            assertNotNull(scanned);
            assertNotNull(looked);
            assertSameLines(rows(scanned), rows(looked), "terrain " + trial);
        }
    }

    @Test
    void tooMuchOfAMeshInOneCellIsLeftAlone() {
        CollisionMesh dense = terrain(new Random(87), 120);
        EsShape shape = new EsShape();
        shape.kind = EsShape.Kind.MESH;
        shape.collisionMesh = dense;
        shape.meshScale.set(1f / 64f);
        assertNull(CellOutline.of(shape, 0, 0.5, 0, NO_TURN, null), "a 120 x 120 grid's triangles in one block");
        assertNull(CellOutline.of(shape, 0, 0.5, 0, NO_TURN, TriangleTree.of(dense)), "and through its tree");
    }

    @Test
    void aSphereInsideIsItsThreeCircles() {
        float[] rows = CellOutline.of(EsShape.sphere(0.3f), 0.5, 0.5, 0.5, NO_TURN, null);
        assertNotNull(rows);
        for (double[] row : rows(rows)) {
            assertEquals(0.3, Math.sqrt(sq(row[0] - 0.5) + sq(row[1] - 0.5) + sq(row[2] - 0.5)), 1e-5);
        }
        assertEquals(3 * 2 * Math.PI * 0.3, length(rows(rows)), 0.01);
    }

    @Test
    void aSphereCentredOnASideIsCutThereOnce() {
        float[] rows = CellOutline.of(EsShape.sphere(0.45f), 0.5, 0.5, 0, NO_TURN, null);
        assertNotNull(rows);
        double onSide = 0;
        for (double[] row : rows(rows)) {
            assertEquals(0.45, Math.sqrt(sq(row[0] - 0.5) + sq(row[1] - 0.5) + sq(row[2])), 2e-3, str(row));
            if (Math.abs(row[2]) < 1e-6 && Math.abs(row[5]) < 1e-6) {
                onSide += Math.sqrt(sq(row[3] - row[0]) + sq(row[4] - row[1]));
            }
        }
        // the circle in that side once: its own ring there is the cut, not drawn over it
        assertEquals(2 * Math.PI * 0.45, onSide, 0.01);
        // the other two rings are halves, the half beyond the side is not in the cell
        assertEquals(2 * Math.PI * 0.45 * 2, length(rows(rows)), 0.03);
    }

    @Test
    void roundShapesAreDrawnOnTheirSurface() {
        Random random = new Random(88);
        int crossing = 0;
        for (int trial = 0; trial < 200; trial++) {
            float r = 0.1f + random.nextFloat() * 1.5f;
            float h = random.nextBoolean() ? 0 : random.nextFloat() * 1.5f;
            EsShape shape = h == 0 ? EsShape.sphere(r) : EsShape.capsule(r, h);
            Quaternionf turn = randomTurn(random);
            double x = -1 + random.nextDouble() * 3, y = -1 + random.nextDouble() * 3, z = -1 + random.nextDouble() * 3;
            float[] rows = CellOutline.of(shape, x, y, z, turn, null);
            assertNotNull(rows);
            Vector3f up = turn.transform(new Vector3f(0, 1, 0));
            for (double[] row : rows(rows)) {
                for (int end = 0; end < 2; end++) {
                    double px = row[end * 3], py = row[end * 3 + 1], pz = row[end * 3 + 2];
                    double d = capsuleDistance(px, py, pz, x, y, z, up, h, r);
                    if (onTwoSides(new double[] {px, py, pz, px, py, pz})) {
                        assertTrue(d <= 1e-3, "a cell edge inside it: " + str(row) + " " + d);
                    } else {
                        assertEquals(0, d, 2e-3, "on the surface: " + str(row) + " trial " + trial);
                    }
                }
                crossing += onASide(row) ? 1 : 0;
            }
        }
        assertTrue(crossing > 100, "many cut across the sides: " + crossing);
    }

    @Test
    void aCapsuleBeyondTheCellIsTheCell() {
        assertCellEdges(CellOutline.of(EsShape.capsule(3f, 1f), 0.5, 0.5, 0.5, NO_TURN, null));
    }

    @Test
    void aCapsuleInsideIsItsOwnOutlineOnce() {
        EsShape capsule = EsShape.capsule(0.2f, 0.2f);
        float[] rows = CellOutline.of(capsule, 0.5, 0.5, 0.5, NO_TURN, null);
        assertNotNull(rows);
        // as finely as a circle of its size is drawn: two segments a twentieth of a block long at most
        List<double[]> expected = new ArrayList<>();
        for (float[] edge : ShapeOutline.edges(capsule, 26)) {
            expected.add(new double[] {
                edge[0] + 0.5, edge[1] + 0.5, edge[2] + 0.5, edge[3] + 0.5, edge[4] + 0.5, edge[5] + 0.5
            });
        }
        assertSameLines(expected, rows(rows), "a capsule");
    }

    @Test
    void aCapsuleOfNoLengthIsASphere() {
        float[] capsule = CellOutline.of(EsShape.capsule(0.3f, 0f), 0.5, 0.5, 0.5, NO_TURN, null);
        float[] sphere = CellOutline.of(EsShape.sphere(0.3f), 0.5, 0.5, 0.5, NO_TURN, null);
        assertNotNull(capsule);
        assertNotNull(sphere);
        assertSameLines(rows(sphere), rows(capsule), "its two rings one");
    }

    @Test
    void aSmallSphereOnASideIsCutThereToo() {
        double r = 0.01;
        float[] rows = CellOutline.of(EsShape.sphere((float) r), 0.51, 0.51, 0, NO_TURN, null);
        assertNotNull(rows);
        double onSide = 0;
        for (double[] row : rows(rows)) {
            if (Math.abs(row[2]) < 1e-6 && Math.abs(row[5]) < 1e-6) {
                onSide += Math.sqrt(sq(row[3] - row[0]) + sq(row[4] - row[1]));
            }
        }
        assertEquals(2 * Math.PI * r, onSide, 0.02 * 2 * Math.PI * r, "the circle where the side cuts it");
        assertEquals(4 * Math.PI * r, length(rows(rows)), 0.02 * 4 * Math.PI * r, "and two half circles");
    }

    @Test
    void aCapsuleTouchingASideKeepsItsLineThere() {
        // standing up, its round side touching the cell's side z = 0 along one line
        float[] rows = CellOutline.of(EsShape.capsule(0.3f, 0.2f), 0.51, 0.5, 0.3, NO_TURN, null);
        assertNotNull(rows);
        assertCovered(new double[] {0.51, 0.3, 0, 0.51, 0.7, 0}, rows(rows), "the line it touches the side along");
        float[] off = CellOutline.of(EsShape.capsule(0.3f, 0.2f), 0.51, 0.5, 0.35, NO_TURN, null);
        assertNotNull(off);
        assertEquals(length(rows(off)), length(rows(rows)), 1e-3, "as long as a hair off the side");
    }

    @Test
    void aFaceOfNoAreaIsNoLine() {
        float[] corners = {-0.2f, 0, -0.1f, 0.2f, 0, -0.1f, 0.2f, 0, 0.1f, -0.2f, 0, 0.1f, 0, 0, 0};
        float[] rows =
                CellOutline.of(meshShape(corners, new int[] {0, 2, 1, 0, 3, 2, 0, 4, 2}), 0.5, 0.5, 0.5, NO_TURN, null);
        assertNotNull(rows);
        assertEquals(4, rows.length / 6, "the rim, not the diagonal a face of no area lies on");
        assertEquals(2 * 0.4 + 2 * 0.2, length(rows(rows)), 1e-5);
    }

    @Test
    void facesWoundEitherWayOrTwiceAreOneFace() {
        float[] corners = {-0.2f, 0, -0.1f, 0.2f, 0, -0.1f, 0.2f, 0, 0.1f, -0.2f, 0, 0.1f};
        int[][] windings = {{0, 2, 1, 0, 2, 3}, {0, 2, 1, 0, 3, 2, 0, 1, 2, 0, 2, 3}};
        for (int[] winding : windings) {
            float[] rows = CellOutline.of(meshShape(corners, winding), 0.5, 0.5, 0.5, NO_TURN, null);
            assertNotNull(rows);
            assertEquals(4, rows.length / 6, "the rim only: " + winding.length / 3 + " faces");
            assertEquals(2 * 0.4 + 2 * 0.2, length(rows(rows)), 1e-5);
        }
    }

    @Test
    void tooManyEdgesInOneCellAreLeftAlone() {
        // 210 small squares apart from each other: 840 rims
        List<Float> positions = new ArrayList<>();
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            for (int j = 0; j < 14; j++) {
                int first = positions.size() / 3;
                float x = 0.05f + i * 0.06f, z = 0.05f + j * 0.06f;
                float[][] square = {{x, z}, {x + 0.02f, z}, {x + 0.02f, z + 0.02f}, {x, z + 0.02f}};
                for (float[] corner : square) {
                    positions.add(corner[0]);
                    positions.add(0.5f);
                    positions.add(corner[1]);
                }
                indices.addAll(List.of(first, first + 2, first + 1, first, first + 3, first + 2));
            }
        }
        assertNull(CellOutline.of(meshShape(floats(positions), ints(indices)), 0, 0, 0, NO_TURN, null));
    }

    @Test
    void aTurnedSheetIsCountedByWhatOfItIsInTheCell() {
        // 968 triangles a square block: the cell holds at most about 1370 of them, the box around it turned into the
        // sheet's own space twice that
        int n = 88;
        float[] positions = new float[(n + 1) * (n + 1) * 3];
        for (int i = 0; i <= n; i++) {
            for (int j = 0; j <= n; j++) {
                int v = (i * (n + 1) + j) * 3;
                positions[v] = -2 + i * 4f / n;
                positions[v + 2] = -2 + j * 4f / n;
            }
        }
        int[] indices = new int[n * n * 6];
        int at = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int a = i * (n + 1) + j, b = (i + 1) * (n + 1) + j;
                for (int corner : new int[] {a, a + 1, b + 1, a, b + 1, b}) {
                    indices[at++] = corner;
                }
            }
        }
        EsShape sheet = meshShape(positions, indices);
        Quaternionf turn = new Quaternionf().rotateXYZ(0.5f, 0.785f, 0.3f);
        Vector3f up = turn.transform(new Vector3f(0, 1, 0));
        for (TriangleTree tree : new TriangleTree[] {null, TriangleTree.of(sheet.collisionMesh)}) {
            float[] rows = CellOutline.of(sheet, 0.5, 0.5, 0.5, turn, tree);
            assertNotNull(rows, "drawn, through its tree: " + (tree != null));
            assertTrue(rows.length > 0);
            for (double[] row : rows(rows)) {
                for (int end = 0; end < 2; end++) {
                    double off = up.x * (row[end * 3] - 0.5)
                            + up.y * (row[end * 3 + 1] - 0.5)
                            + up.z * (row[end * 3 + 2] - 0.5);
                    assertEquals(0, off, 1e-4, "on the sheet: " + str(row));
                }
            }
        }
    }

    @Test
    void rowsAlongOneLineOnASideAreOne() {
        // a strip of fifty squares lying on the cell's floor: its two long rims are fifty pieces each
        List<Float> positions = new ArrayList<>();
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i <= 50; i++) {
            positions.addAll(List.of(0.1f + i * 0.016f, 0f, 0.4f, 0.1f + i * 0.016f, 0f, 0.6f));
        }
        for (int i = 0; i < 50; i++) {
            int a = i * 2, b = a + 1, c = a + 3, d = a + 2;
            indices.addAll(List.of(a, b, c, a, c, d));
        }
        float[] rows = CellOutline.of(meshShape(floats(positions), ints(indices)), 0, 0, 0, NO_TURN, null);
        assertNotNull(rows);
        assertEquals(4, rows.length / 6, "each rim one line");
        assertEquals(2 * 0.8 + 2 * 0.2, length(rows(rows)), 1e-4);
    }

    @Test
    void boxesAndHullsOnTheGridAreTheirPieceOfTheCell() {
        // faces on the cell's sides, edges along its edges, corners on its corners: every tie the cut has to settle
        Random random = new Random(89);
        Quaternionf[] halfTurns = {
            new Quaternionf(), new Quaternionf(1, 0, 0, 0), new Quaternionf(0, 1, 0, 0), new Quaternionf(0, 0, 1, 0)
        };
        int pieces = 0;
        for (int trial = 0; trial < 300; trial++) {
            float hx = quarters(random, 1, 4), hy = quarters(random, 1, 4), hz = quarters(random, 1, 4);
            double x = quarters(random, -2, 6), y = quarters(random, -2, 6), z = quarters(random, -2, 6);
            float[] rows = CellOutline.of(EsShape.box(hx, hy, hz), x, y, z, NO_TURN, null);
            assertNotNull(rows);
            List<double[]> planes = cellPlanes();
            planes.add(new double[] {1, 0, 0, x + hx});
            planes.add(new double[] {-1, 0, 0, hx - x});
            planes.add(new double[] {0, 1, 0, y + hy});
            planes.add(new double[] {0, -1, 0, hy - y});
            planes.add(new double[] {0, 0, 1, z + hz});
            planes.add(new double[] {0, 0, -1, hz - z});
            List<double[]> expected = brute(planes);
            assertSameLines(expected, rows(rows), "box " + trial);
            pieces += expected.isEmpty() ? 0 : 1;
        }
        for (int trial = 0; trial < 300; trial++) {
            int count = 5 + random.nextInt(6);
            float[] points = new float[count * 3];
            for (int i = 0; i < points.length; i++) {
                points[i] = quarters(random, -4, 4);
            }
            QuickHull.Hull hull = QuickHull.build(points, count, EsShape.MAX_CONVEX_POINTS);
            if (hull == null) {
                continue;
            }
            Quaternionf turn = halfTurns[random.nextInt(halfTurns.length)];
            double x = quarters(random, -2, 6), y = quarters(random, -2, 6), z = quarters(random, -2, 6);
            float[] rows = CellOutline.of(EsShape.convex(hull.vertices(), hull.triangles()), x, y, z, turn, null);
            assertNotNull(rows);
            List<double[]> expected = brute(hullPlanes(hull, turn, x, y, z));
            assertSameLines(expected, rows(rows), "hull " + trial);
            pieces += expected.isEmpty() ? 0 : 1;
        }
        assertTrue(pieces > 300, "most trials reach the cell: " + pieces);
    }

    @Test
    void aHullOfTooFewCornersOrFacesIsTheBoxAroundThem() {
        Quaternionf turn = new Quaternionf().rotateXYZ(0.3f, 0.5f, 0.7f);
        float[] three = {-0.2f, -0.1f, 0, 0.2f, 0.1f, 0.15f, 0, 0.2f, -0.1f};
        float[] four = {-0.2f, -0.1f, 0, 0.2f, 0.1f, 0.15f, 0, 0.2f, -0.1f, 0.1f, -0.1f, 0.1f};
        Vector3f middle = turn.transform(new Vector3f(0, 0.05f, 0.025f));
        float[] box = CellOutline.of(
                EsShape.box(0.2f, 0.15f, 0.125f), 0.5 + middle.x, 0.5 + middle.y, 0.5 + middle.z, turn, null);
        assertNotNull(box);
        for (EsShape hull : new EsShape[] {
            EsShape.convex(three, new int[] {0, 1, 2}), EsShape.convex(four, new int[] {0, 1, 2, 0, 2, 3, 0, 3, 1})
        }) {
            float[] rows = CellOutline.of(hull, 0.5, 0.5, 0.5, turn, null);
            assertNotNull(rows);
            assertSameLines(rows(box), rows(rows), hull.hullPoints().length / 3 + " corners");
        }
    }

    @Test
    void aHullWithACornerMissingDrawsWhatItCanButNotTheCellsEdges() {
        float[] points = {-3, 0, 0, 3, 0, 0, 0, -3, 0, 0, 3, 0, 0, 0, -3, 0, 0, 3};
        QuickHull.Hull octahedron = QuickHull.build(points, 6, EsShape.MAX_CONVEX_POINTS);
        assertNotNull(octahedron);
        assertCellEdges(CellOutline.of(
                EsShape.convex(octahedron.vertices(), octahedron.triangles()), 0.5, 0.5, 0.5, NO_TURN, null));
        int[] broken = octahedron.triangles().clone();
        broken[4] = 999;
        float[] rows = CellOutline.of(EsShape.convex(octahedron.vertices(), broken), 0.5, 0.5, 0.5, NO_TURN, null);
        assertNotNull(rows);
        // what is left of it bounds no inside, so nothing says the cell is in it
        assertEquals(0, rows.length);
    }

    @Test
    void tooManyTrianglesNearTheCellAreLeftAloneThoughNoneAreInIt() {
        // the cell turned an eighth round into the mesh's own space: the box around it there has room beside it
        int count = 17_000;
        float[] positions = new float[count * 9];
        int[] indices = new int[count * 3];
        for (int t = 0; t < count; t++) {
            float[] triangle = {0.6f, 0, 0.6f, 0.61f, 0, 0.6f, 0.6f, 0, 0.61f};
            System.arraycopy(triangle, 0, positions, t * 9, 9);
            indices[t * 3] = t * 3;
            indices[t * 3 + 1] = t * 3 + 1;
            indices[t * 3 + 2] = t * 3 + 2;
        }
        EsShape mesh = meshShape(positions, indices);
        Quaternionf turn = new Quaternionf().rotateY((float) (Math.PI / 4));
        assertNull(CellOutline.of(mesh, 0.5, 0.5, 0.5, turn, null));
        assertNull(CellOutline.of(mesh, 0.5, 0.5, 0.5, turn, TriangleTree.of(mesh.collisionMesh)), "through its tree");
        float[] unturned = CellOutline.of(mesh, 0.5, 0.5, 0.5, NO_TURN, null);
        assertNotNull(unturned, "not near the cell unturned");
        assertEquals(0, unturned.length);
    }

    @Test
    void cornersAtZeroAndMinusZeroAreOne() {
        // a quad split for its UVs, the copies of two corners written with a -0
        float[] corners = {0, 0, 0, 0.4f, 0, 0, 0.4f, 0, 0.2f, 0, 0, 0.2f, -0f, -0f, -0f, 0.4f, -0f, 0.2f};
        float[] rows = CellOutline.of(meshShape(corners, new int[] {0, 1, 2, 4, 5, 3}), 0.3, 0.5, 0.4, NO_TURN, null);
        assertNotNull(rows);
        assertEquals(4, rows.length / 6, "the rim; no seam along the diagonal");
        assertEquals(2 * 0.4 + 2 * 0.2, length(rows(rows)), 1e-5);
    }

    @Test
    void aBladesEdgeIsDrawn() {
        // two faces folded half a degree from onto each other
        double fold = Math.toRadians(0.5);
        float[] corners = {
            0, 0, 0, 0.5f, 0, 0, 0.25f, 0, 0.5f, 0.25f, (float) (0.5 * Math.sin(fold)), (float) (0.5 * Math.cos(fold))
        };
        float[] rows = CellOutline.of(meshShape(corners, new int[] {0, 1, 2, 1, 0, 3}), 0.25, 0.5, 0.25, NO_TURN, null);
        assertNotNull(rows);
        assertEquals(5, rows.length / 6, "both faces' rims and the edge they fold at");
        assertCovered(new double[] {0.25, 0.5, 0.25, 0.75, 0.5, 0.25}, rows(rows), "the fold");
    }

    @Test
    void aCornerOnlyJustInTheCellIsNoLine() {
        double in = 5e-5;
        float[] rows = CellOutline.of(EsShape.box(0.5f, 0.5f, 0.5f), in - 0.5, in - 0.5, in - 0.5, NO_TURN, null);
        assertNotNull(rows);
        assertEquals(0, rows.length, "a speck");
        float[] more = CellOutline.of(EsShape.box(0.5f, 0.5f, 0.5f), -0.499, -0.499, -0.499, NO_TURN, null);
        assertNotNull(more);
        assertTrue(more.length > 0, "a thousandth of a block in is drawn");
    }

    @Test
    void aRingAHairOffASideIsTheCutThereOnce() {
        float[] rows = CellOutline.of(EsShape.sphere(0.45f), 0.5, 0.5, 2e-4, NO_TURN, null);
        assertNotNull(rows);
        // the cut on that side, and the half of each of the other two rings in the cell; not the ring by the cut too
        assertEquals(2 * Math.PI * 0.45 * 2, length(rows(rows)), 0.03);
    }

    @Test
    void aThinRodThroughASideAtASlantIsCutThereAsItsEllipse() {
        double r = 0.01f;
        for (float lean : new float[] {0.6f, 1.2f, 1.4f}) {
            // leaning across the cell's corner, so the box around it is no help
            Quaternionf turn = new Quaternionf().rotateY((float) (Math.PI / 4)).rotateZ(lean);
            Vector3f up = turn.transform(new Vector3f(0, 1, 0));
            float[] rows = CellOutline.of(EsShape.capsule((float) r, 2f), 0.5, 0, 0.5, turn, null);
            assertNotNull(rows);
            double a = r / Math.cos(lean), b = r;
            double ellipse = Math.PI * (3 * (a + b) - Math.sqrt((3 * a + b) * (a + 3 * b)));
            double onFloor = 0;
            for (double[] row : rows(rows)) {
                if (Math.abs(row[1]) < 1e-6 && Math.abs(row[4]) < 1e-6) {
                    onFloor += Math.sqrt(sq(row[3] - row[0]) + sq(row[5] - row[2]));
                    for (int end = 0; end < 2; end++) {
                        double d = capsuleDistance(row[end * 3], 0, row[end * 3 + 2], 0.5, 0, 0.5, up, 2f, (float) r);
                        // rows along one line on a side are one, within a ten-thousandth of it
                        assertEquals(0, d, 2e-4, "on its surface: " + str(row));
                    }
                }
            }
            assertEquals(ellipse, onFloor, 0.01 * ellipse, "leaning " + lean);
        }
    }

    @Test
    void aLogLyingOnASideIsCutThereAlongItsLength() {
        double r = 0.3f;
        for (double yaw : new double[] {1, 3, 30}) {
            for (double sunk : new double[] {2e-6, 5e-5}) {
                Quaternionf turn =
                        new Quaternionf().rotateY((float) Math.toRadians(yaw)).rotateZ((float) (Math.PI / 2));
                float[] rows = CellOutline.of(EsShape.capsule((float) r, 2f), 0.5, r - sunk, 0.5, turn, null);
                assertNotNull(rows);
                double onFloor = 0;
                for (double[] row : rows(rows)) {
                    // the cell's own edges through the part sunk are drawn too, and are not the cut
                    if (Math.abs(row[1]) < 1e-6 && Math.abs(row[4]) < 1e-6 && !onTwoSides(row)) {
                        onFloor += Math.sqrt(sq(row[3] - row[0]) + sq(row[5] - row[2]));
                    }
                }
                // both sides of the thin strip it is sunk by, across the cell; not its own line between them
                assertEquals(2 / Math.cos(Math.toRadians(yaw)), onFloor, 0.01, "yaw " + yaw + ", sunk " + sunk);
            }
        }
    }

    @Test
    void aCapsuleOfNegativeHalfHeightIsItsSize() {
        Quaternionf turn = new Quaternionf().rotateXYZ(0.4f, 0.2f, 0.9f);
        float[] negative = CellOutline.of(EsShape.capsule(0.3f, -0.4f), 0.5, 0.3, 0.5, turn, null);
        float[] positive = CellOutline.of(EsShape.capsule(0.3f, 0.4f), 0.5, 0.3, 0.5, turn, null);
        assertNotNull(negative);
        assertNotNull(positive);
        assertSameLines(rows(positive), rows(negative), "as long as the physics makes it");
    }

    // ---- what the rows must be ----

    private static void assertCellEdges(float[] rows) {
        assertNotNull(rows);
        List<double[]> expected = new ArrayList<>();
        for (int axis = 0; axis < 3; axis++) {
            for (int corner = 0; corner < 4; corner++) {
                double[] a = new double[3];
                a[(axis + 1) % 3] = corner & 1;
                a[(axis + 2) % 3] = corner >> 1;
                double[] b = a.clone();
                b[axis] = 1;
                expected.add(new double[] {a[0], a[1], a[2], b[0], b[1], b[2]});
            }
        }
        assertSameLines(expected, rows(rows), "the cell");
        assertEquals(12, rows.length / 6, "each edge once");
    }

    private static void assertSquareAt(float[] rows, double height) {
        assertNotNull(rows);
        List<double[]> expected = List.of(
                new double[] {0, height, 0, 1, height, 0},
                new double[] {1, height, 0, 1, height, 1},
                new double[] {1, height, 1, 0, height, 1},
                new double[] {0, height, 1, 0, height, 0});
        assertSameLines(expected, rows(rows), "a square at " + height);
        assertEquals(4, rows.length / 6, "each side once");
    }

    /**
     * Every point of each line is on the other set, both ways, and the two are as long: neither has a line the other
     * has not, nor one drawn twice.
     */
    private static void assertSameLines(List<double[]> expected, List<double[]> actual, String what) {
        List<double[]> merged = merge(expected);
        for (double[] row : actual) {
            assertCovered(row, merged, what + ": drawn but not of the piece");
        }
        for (double[] row : merged) {
            assertCovered(row, actual, what + ": of the piece but not drawn");
        }
        assertEquals(length(merged), length(actual), 1e-3, what + ": as long");
    }

    private static void assertCovered(double[] row, List<double[]> by, String message) {
        for (int i = 0; i <= 10; i++) {
            double t = i / 10.0;
            double px = row[0] + (row[3] - row[0]) * t,
                    py = row[1] + (row[4] - row[1]) * t,
                    pz = row[2] + (row[5] - row[2]) * t;
            double nearest = Double.MAX_VALUE;
            for (double[] other : by) {
                nearest = Math.min(nearest, distanceToSegment(px, py, pz, other));
            }
            assertTrue(nearest < 3e-4, message + " " + str(row) + " at " + t + " (" + nearest + ")");
        }
    }

    // ---- the piece by brute force ----

    /** {@code [nx, ny, nz, d]}: inside is {@code n . p <= d}. The cell's six. */
    private static List<double[]> cellPlanes() {
        List<double[]> planes = new ArrayList<>();
        planes.add(new double[] {-1, 0, 0, 0});
        planes.add(new double[] {1, 0, 0, 1});
        planes.add(new double[] {0, -1, 0, 0});
        planes.add(new double[] {0, 1, 0, 1});
        planes.add(new double[] {0, 0, -1, 0});
        planes.add(new double[] {0, 0, 1, 1});
        return planes;
    }

    private static List<double[]> hullPlanes(QuickHull.Hull hull, Quaternionf turn, double x, double y, double z) {
        float[] v = hull.vertices();
        int[] t = hull.triangles();
        List<double[]> planes = cellPlanes();
        double[] p = new double[v.length];
        double mx = 0, my = 0, mz = 0;
        for (int i = 0; i < v.length; i += 3) {
            Vector3f at = turn.transform(new Vector3f(v[i], v[i + 1], v[i + 2]));
            p[i] = at.x + x;
            p[i + 1] = at.y + y;
            p[i + 2] = at.z + z;
            mx += p[i];
            my += p[i + 1];
            mz += p[i + 2];
        }
        mx /= v.length / 3.0;
        my /= v.length / 3.0;
        mz /= v.length / 3.0;
        for (int f = 0; f < t.length; f += 3) {
            int a = t[f] * 3, b = t[f + 1] * 3, c = t[f + 2] * 3;
            double ux = p[b] - p[a], uy = p[b + 1] - p[a + 1], uz = p[b + 2] - p[a + 2];
            double vx = p[c] - p[a], vy = p[c + 1] - p[a + 1], vz = p[c + 2] - p[a + 2];
            double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (length < 1e-12) {
                continue;
            }
            nx /= length;
            ny /= length;
            nz /= length;
            if (nx * (p[a] - mx) + ny * (p[a + 1] - my) + nz * (p[a + 2] - mz) < 0) {
                nx = -nx;
                ny = -ny;
                nz = -nz;
            }
            planes.add(new double[] {nx, ny, nz, nx * p[a] + ny * p[a + 1] + nz * p[a + 2]});
        }
        return planes;
    }

    /**
     * Every edge of the solid inside all of {@code planes}, the cell's six first: each two planes' line, clipped by all
     * the others. Not where two of the solid's faces fold by less than {@link ShapeOutline#FLAT} — a hull's faces made
     * of nearly one plane — which nobody modelled as an edge and no outline draws.
     */
    private static List<double[]> brute(List<double[]> planes) {
        List<double[]> edges = new ArrayList<>();
        for (int i = 0; i < planes.size(); i++) {
            for (int j = i + 1; j < planes.size(); j++) {
                double[] a = planes.get(i), b = planes.get(j);
                double dx = a[1] * b[2] - a[2] * b[1], dy = a[2] * b[0] - a[0] * b[2], dz = a[0] * b[1] - a[1] * b[0];
                double cross = dx * dx + dy * dy + dz * dz;
                boolean folds = i < 6 || 1 - (a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) > ShapeOutline.FLAT;
                if (cross < 1e-10 || !folds) {
                    continue;
                }
                // the point of the line nearest the origin
                double[] bxd = {b[1] * dz - b[2] * dy, b[2] * dx - b[0] * dz, b[0] * dy - b[1] * dx};
                double[] dxa = {dy * a[2] - dz * a[1], dz * a[0] - dx * a[2], dx * a[1] - dy * a[0]};
                double px = (a[3] * bxd[0] + b[3] * dxa[0]) / cross;
                double py = (a[3] * bxd[1] + b[3] * dxa[1]) / cross;
                double pz = (a[3] * bxd[2] + b[3] * dxa[2]) / cross;
                double from = -1e9, to = 1e9;
                for (int k = 0; k < planes.size() && from < to; k++) {
                    if (k == i || k == j) {
                        continue;
                    }
                    double[] c = planes.get(k);
                    double rate = c[0] * dx + c[1] * dy + c[2] * dz;
                    double room = c[3] + 1e-9 - (c[0] * px + c[1] * py + c[2] * pz);
                    if (Math.abs(rate) < 1e-12) {
                        if (room < 0) {
                            from = to;
                        }
                    } else if (rate > 0) {
                        to = Math.min(to, room / rate);
                    } else {
                        from = Math.max(from, room / rate);
                    }
                }
                if ((to - from) * Math.sqrt(cross) > 1e-6) {
                    edges.add(new double[] {
                        px + dx * from, py + dy * from, pz + dz * from, px + dx * to, py + dy * to, pz + dz * to
                    });
                }
            }
        }
        return edges;
    }

    /** Collinear overlapping rows as one. */
    private static List<double[]> merge(List<double[]> rows) {
        List<double[]> out = new ArrayList<>();
        boolean[] used = new boolean[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            if (used[i]) {
                continue;
            }
            double[] base = rows.get(i);
            double[] d = direction(base);
            List<double[]> spans = new ArrayList<>();
            for (int j = i; j < rows.size(); j++) {
                double[] row = rows.get(j);
                if (used[j]) {
                    continue;
                }
                double[] e = direction(row);
                if (Math.abs(d[0] * e[0] + d[1] * e[1] + d[2] * e[2]) > 1 - 1e-6
                        && lineDistance(base, d, row[0], row[1], row[2]) < 1e-5
                        && lineDistance(base, d, row[3], row[4], row[5]) < 1e-5) {
                    used[j] = true;
                    double t0 = dot(d, row[0] - base[0], row[1] - base[1], row[2] - base[2]);
                    double t1 = dot(d, row[3] - base[0], row[4] - base[1], row[5] - base[2]);
                    spans.add(new double[] {Math.min(t0, t1), Math.max(t0, t1)});
                }
            }
            spans.sort((x, y) -> Double.compare(x[0], y[0]));
            double from = spans.get(0)[0], to = spans.get(0)[1];
            for (int k = 1; k <= spans.size(); k++) {
                if (k < spans.size() && spans.get(k)[0] <= to + 1e-6) {
                    to = Math.max(to, spans.get(k)[1]);
                    continue;
                }
                if (to - from > 1e-6) {
                    out.add(new double[] {
                        base[0] + d[0] * from, base[1] + d[1] * from, base[2] + d[2] * from,
                        base[0] + d[0] * to, base[1] + d[1] * to, base[2] + d[2] * to
                    });
                }
                if (k < spans.size()) {
                    from = spans.get(k)[0];
                    to = spans.get(k)[1];
                }
            }
        }
        return out;
    }

    // ---- shapes ----

    private static Quaternionf randomTurn(Random random) {
        return new Quaternionf()
                .rotateXYZ(random.nextFloat() * 7f, random.nextFloat() * 7f, random.nextFloat() * 7f)
                .normalize();
    }

    /** A whole number of quarters, from {@code from} quarters to {@code to}. */
    private static float quarters(Random random, int from, int to) {
        return (from + random.nextInt(to - from + 1)) / 4f;
    }

    private static QuickHull.Hull randomHull(Random random, float size) {
        float[] points = new float[3 * 16];
        for (int i = 0; i < 16; i++) {
            Vector3f at = new Vector3f(
                            (float) random.nextGaussian(), (float) random.nextGaussian(), (float) random.nextGaussian())
                    .normalize(size * (0.6f + 0.4f * random.nextFloat()));
            at.mul(1f, 0.5f + random.nextFloat(), 1f);
            points[i * 3] = at.x;
            points[i * 3 + 1] = at.y;
            points[i * 3 + 2] = at.z;
        }
        QuickHull.Hull hull = QuickHull.build(points, 16, EsShape.MAX_CONVEX_POINTS);
        assertNotNull(hull);
        return hull;
    }

    private static EsShape meshShape(float[] positions, int[] indices) {
        EsShape shape = new EsShape();
        shape.kind = EsShape.Kind.MESH;
        shape.collisionMesh = CollisionMesh.of(positions, indices);
        assertNotNull(shape.collisionMesh);
        return shape;
    }

    /** A bumpy {@code n} by {@code n} grid of one block squares, two triangles each. */
    private static CollisionMesh terrain(Random random, int n) {
        float[] positions = new float[(n + 1) * (n + 1) * 3];
        for (int i = 0; i <= n; i++) {
            for (int j = 0; j <= n; j++) {
                int v = (i * (n + 1) + j) * 3;
                positions[v] = i;
                positions[v + 1] = (float) (random.nextGaussian() * 0.6);
                positions[v + 2] = j;
            }
        }
        int[] indices = new int[n * n * 6];
        int at = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int a = i * (n + 1) + j, b = (i + 1) * (n + 1) + j, c = b + 1, d = a + 1;
                indices[at++] = a;
                indices[at++] = d;
                indices[at++] = c;
                indices[at++] = a;
                indices[at++] = c;
                indices[at++] = b;
            }
        }
        return CollisionMesh.of(positions, indices);
    }

    // ---- arithmetic ----

    private static double capsuleDistance(
            double px, double py, double pz, double x, double y, double z, Vector3f up, float h, float r) {
        double ax = x - up.x * h, ay = y - up.y * h, az = z - up.z * h;
        double wx = px - ax, wy = py - ay, wz = pz - az;
        double along = Math.min(2 * h, Math.max(0, wx * up.x + wy * up.y + wz * up.z));
        return Math.sqrt(sq(wx - up.x * along) + sq(wy - up.y * along) + sq(wz - up.z * along)) - r;
    }

    private static boolean onTwoSides(double[] row) {
        int sides = 0;
        for (int axis = 0; axis < 3; axis++) {
            boolean low = Math.abs(row[axis]) < 1e-6 && Math.abs(row[axis + 3]) < 1e-6;
            boolean high = Math.abs(row[axis] - 1) < 1e-6 && Math.abs(row[axis + 3] - 1) < 1e-6;
            sides += low || high ? 1 : 0;
        }
        return sides >= 2;
    }

    private static boolean onASide(double[] row) {
        for (int axis = 0; axis < 3; axis++) {
            if ((Math.abs(row[axis]) < 1e-6 && Math.abs(row[axis + 3]) < 1e-6)
                    || (Math.abs(row[axis] - 1) < 1e-6 && Math.abs(row[axis + 3] - 1) < 1e-6)) {
                return true;
            }
        }
        return false;
    }

    private static List<double[]> rows(float[] flat) {
        List<double[]> rows = new ArrayList<>();
        for (int i = 0; i + 5 < flat.length; i += 6) {
            rows.add(new double[] {flat[i], flat[i + 1], flat[i + 2], flat[i + 3], flat[i + 4], flat[i + 5]});
        }
        return rows;
    }

    private static double length(List<double[]> rows) {
        double sum = 0;
        for (double[] row : rows) {
            sum += Math.sqrt(sq(row[3] - row[0]) + sq(row[4] - row[1]) + sq(row[5] - row[2]));
        }
        return sum;
    }

    private static double[] direction(double[] row) {
        double dx = row[3] - row[0], dy = row[4] - row[1], dz = row[5] - row[2];
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return new double[] {dx / length, dy / length, dz / length};
    }

    private static double dot(double[] d, double x, double y, double z) {
        return d[0] * x + d[1] * y + d[2] * z;
    }

    private static double lineDistance(double[] base, double[] d, double x, double y, double z) {
        double t = dot(d, x - base[0], y - base[1], z - base[2]);
        return Math.sqrt(sq(x - base[0] - d[0] * t) + sq(y - base[1] - d[1] * t) + sq(z - base[2] - d[2] * t));
    }

    private static double distanceToSegment(double px, double py, double pz, double[] row) {
        double dx = row[3] - row[0], dy = row[4] - row[1], dz = row[5] - row[2];
        double length = dx * dx + dy * dy + dz * dz;
        double t = length == 0
                ? 0
                : Math.max(0, Math.min(1, ((px - row[0]) * dx + (py - row[1]) * dy + (pz - row[2]) * dz) / length));
        return Math.sqrt(sq(px - row[0] - dx * t) + sq(py - row[1] - dy * t) + sq(pz - row[2] - dz * t));
    }

    private static double sq(double value) {
        return value * value;
    }

    private static float[] floats(List<Float> values) {
        float[] out = new float[values.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = values.get(i);
        }
        return out;
    }

    private static int[] ints(List<Integer> values) {
        int[] out = new int[values.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = values.get(i);
        }
        return out;
    }

    private static String str(double[] row) {
        return String.format("(%.4f %.4f %.4f)-(%.4f %.4f %.4f)", row[0], row[1], row[2], row[3], row[4], row[5]);
    }
}
