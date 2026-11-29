package charter.mc.discord;

/** Test access to RoleSync's package-private retry rule. */
public final class RoleSyncAccess {
    private RoleSyncAccess() {
    }

    public static boolean createDue(Long failedAt, long now) {
        return RoleSync.createDue(failedAt, now);
    }
}
