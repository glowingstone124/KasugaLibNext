package cn.kycraft.lattice.scripting.module;

/** Thrown when two script packages claim the same package name. */
public class DuplicatePackageException extends RuntimeException {
    /** The duplicate package name. */
    private final String packageName;
    /** The source that registered the name first. */
    private final String existingSource;

    /**
     * Creates an exception for a duplicate package registration.
     *
     * @param packageName duplicate package name
     * @param existingSource source that registered the name first
     */
    public DuplicatePackageException(String packageName, String existingSource) {
        super("Duplicate package name: " + packageName + " (already registered from " + existingSource + ")");
        this.packageName = packageName;
        this.existingSource = existingSource;
    }

    /**
     * Returns the duplicate package name.
     *
     * @return the package name claimed by multiple packages
     */
    public String getPackageName() {
        return packageName;
    }

    /**
     * Returns the source of the existing package registration.
     *
     * @return the source that registered the name first
     */
    public String getExistingSource() {
        return existingSource;
    }
}
