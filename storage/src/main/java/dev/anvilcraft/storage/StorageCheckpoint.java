package dev.anvilcraft.storage;

record StorageCheckpoint(int offset, int size, StorageLimits limits, long usedSpace) {
}
