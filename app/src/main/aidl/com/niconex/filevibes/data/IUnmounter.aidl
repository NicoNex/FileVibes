package com.niconex.filevibes.data;

interface IUnmounter {
    // The transaction Shizuku ends the service with.
    void destroy() = 16777114;

    /** Unmounts the volume with this file system UUID; false when that failed. */
    boolean unmount(String uuid) = 1;
}
