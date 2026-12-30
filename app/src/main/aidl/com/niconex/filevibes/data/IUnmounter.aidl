package com.niconex.filevibes.data;

interface IUnmounter {
    // The transaction Shizuku ends the service with.
    void destroy() = 16777114;

    /** Unmounts the volume with this file system UUID; returns what went wrong, or "". */
    String unmount(String uuid) = 1;
}
