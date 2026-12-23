package dev.anvilcraft.storage;

import net.neoforged.neoforge.transfer.transaction.SnapshotJournal;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

import java.util.ArrayList;
import java.util.List;

/// 子事务只记操作起点，回滚时逆序还原被改写的槽，避免复制整个仓库。
final class StorageJournal extends SnapshotJournal<StorageCheckpoint> {
    private final ItemStorage storage;
    private final Runnable onChange;
    private final List<SlotChange> changes = new ArrayList<>();
    private long revision;

    StorageJournal(ItemStorage storage, Runnable onChange) {
        this.storage = storage;
        this.onChange = onChange;
    }

    long revision() {
        return this.revision;
    }

    void record(int index, StoredItem before, TransactionContext transaction) {
        this.updateSnapshots(transaction);
        this.changes.add(new SlotChange(index, before));
    }

    @Override
    protected StorageCheckpoint createSnapshot() {
        return this.storage.checkpoint(this.changes.size());
    }

    @Override
    protected void revertToSnapshot(StorageCheckpoint snapshot) {
        while (this.changes.size() > snapshot.offset()) {
            SlotChange change = this.changes.removeLast();
            this.storage.replace(change.index(), change.previous());
        }
        this.storage.restore(snapshot);
    }

    @Override
    protected void onRootCommit(StorageCheckpoint originalState) {
        this.changes.clear();
        this.revision++;
        this.onChange.run();
    }
}
