package app.inairos.toolkit;

/** How the compass reads and turns for the Pod's placement (gravity + magnetometer rotation matrix). */
final class CompassView {
    /**
     * Flat: where the screen's top edge points (Android's azimuth). Standing on any edge: the direction
     * the viewer faces, which is out of the back of the Pod, like phone compass apps held upright.
     * The matrix is SensorManager.getRotationMatrix output, row-major, world = R * device.
     */
    static float heading(float[] matrix, int geometry) {
        if (standing(geometry)) return (float) Math.toDegrees(Math.atan2(-matrix[2], -matrix[5]));
        return (float) Math.toDegrees(Math.atan2(matrix[1], matrix[4]));
    }
    static boolean standing(int geometry) {
        return LevelReadoutOrientation.side(geometry) || LevelReadoutOrientation.upright(geometry);
    }
    /** Clockwise canvas turn that keeps the compass upright to the viewer (+X up is the verified +90). */
    static int rotation(int geometry) {
        return switch (geometry) {
            case LevelReadoutOrientation.SIDE_POSITIVE -> 90;
            case LevelReadoutOrientation.SIDE_NEGATIVE -> -90;
            case LevelReadoutOrientation.UPRIGHT_NEGATIVE -> 180;
            default -> 0;
        };
    }
    private CompassView() { }
}
