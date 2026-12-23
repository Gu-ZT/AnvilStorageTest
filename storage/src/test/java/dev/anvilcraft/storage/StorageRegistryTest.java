package dev.anvilcraft.storage;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

class StorageRegistryTest {
    private final Identifier first = Identifier.fromNamespaceAndPath("example", "first");
    private final Identifier second = Identifier.fromNamespaceAndPath("example", "second");

    @Test
    void duplicateRegistrationLeavesBothMappingsAndSnapshotsIntact() {
        var registry = new StorageRegistry<Object>();
        var original = registry.register(this.first, new Object());
        final var snapshot = registry.values();
        var other = new Object();
        Assertions.assertThrows(IllegalArgumentException.class, () -> registry.register(this.first, other));
        Assertions.assertThrows(IllegalArgumentException.class, () -> registry.register(this.second, original));
        Assertions.assertThrows(IllegalArgumentException.class, () -> registry.id(other));
        Assertions.assertSame(original, registry.find(this.first).orElseThrow());
        Assertions.assertEquals(this.first, registry.id(original));
        registry.register(this.second, other);
        Assertions.assertEquals(List.of(original), snapshot);
        Assertions.assertThrows(UnsupportedOperationException.class, snapshot::clear);
        Assertions.assertEquals(List.of(original, other), registry.values());
    }

    @Test
    void networkUsesIdsAcrossDifferentRegistrationOrdersAndRejectsMissingIds() {
        var sender = new StorageRegistry<Object>();
        var receiver = new StorageRegistry<Object>();
        var codec = receiver.streamCodec();
        var firstSent = sender.register(this.first, new Object());
        var secondSent = sender.register(this.second, new Object());
        var secondReceived = receiver.register(this.second, new Object());
        var buffer = Unpooled.buffer();
        try {
            sender.streamCodec().encode(buffer, firstSent);
            Assertions.assertThrows(DecoderException.class, () -> codec.decode(buffer));
            var firstReceived = receiver.register(this.first, new Object());
            sender.streamCodec().encode(buffer, firstSent);
            sender.streamCodec().encode(buffer, secondSent);
            Assertions.assertSame(firstReceived, codec.decode(buffer));
            Assertions.assertSame(secondReceived, codec.decode(buffer));
            Assertions.assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void legacyNamesReadAsBuiltinsAndSaveAsQualifiedIds() {
        var ops = NbtOps.INSTANCE;
        var names = Map.of("shared", StorageMode.SHARED, "per_type", StorageMode.PER_TYPE, "unlimited", StorageMode.UNLIMITED);
        names.forEach((name, mode) -> {
            var decoded = StorageMode.CODEC.parse(ops, ops.createString(name)).getOrThrow();
            Assertions.assertSame(mode, decoded);
            Assertions.assertEquals(ops.createString("anvilstorage:" + name), StorageMode.CODEC.encodeStart(ops, decoded).getOrThrow());
        });
        for (String name : List.of("example:shared", "missing", "Bad ID", ":shared")) {
            Assertions.assertTrue(StorageMode.CODEC.parse(ops, ops.createString(name)).isError());
        }
        Assertions.assertThrows(IllegalArgumentException.class, () -> new StorageLimits(new StorageMode(null, null), 1, 10));
    }
}
