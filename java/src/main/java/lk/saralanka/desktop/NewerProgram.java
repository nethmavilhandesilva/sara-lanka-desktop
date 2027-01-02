package lk.saralanka.desktop;

import java.net.URL;
import java.net.URLClassLoader;

/** Loads the program's own classes and files from the jar of a small update, and everything else from the installed program. */
final class NewerProgram extends URLClassLoader {

    private static final String OWN_CLASSES = "lk.saralanka.";
    private static final String OWN_FILES = "lk/saralanka/";

    NewerProgram(URL jar) {
        super(new URL[] {jar}, NewerProgram.class.getClassLoader());
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (!name.startsWith(OWN_CLASSES)) {
            return super.loadClass(name, resolve);
        }
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            return loaded != null ? loaded : findClass(name);
        }
    }

    @Override
    public URL getResource(String name) {
        return name.startsWith(OWN_FILES) ? findResource(name) : super.getResource(name);
    }
}
