package dev.anvilcraft.storage;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/// 以命名空间 ID 标识存储扩展。注册只允许追加，已保存或已发送的 ID 不会被其他实现占用。
///
/// 宿主应在两端加载模组时注册相同的条目。注册顺序只影响本地展示，不参与网络编码。
///
/// @param <T> 由宿主提供的规则或操作类型
public final class StorageRegistry<T> {
    private final Map<Identifier, T> entries = new LinkedHashMap<>();
    private final Map<T, Identifier> ids = new IdentityHashMap<>();

    /// 创建独立的注册表。不同表之间允许复用相同的 ID。
    public StorageRegistry() {
    }

    /// 注册并返回原实例。重复 ID 或同一实例绑定多个 ID 时拒绝注册，保留已有映射。
    public synchronized T register(Identifier id, T entry) {
        Objects.requireNonNull(id);
        Objects.requireNonNull(entry);
        if (this.entries.containsKey(id)) {
            throw new IllegalArgumentException("存储扩展 ID 重复：" + id);
        }
        if (this.ids.containsKey(entry)) {
            throw new IllegalArgumentException("存储扩展已注册为：" + this.ids.get(entry));
        }
        this.entries.put(id, entry);
        this.ids.put(entry, id);
        return entry;
    }

    /// 按 ID 查找规则，不将缺失的扩展替换成其他规则。
    public synchronized Optional<T> find(Identifier id) {
        return Optional.ofNullable(this.entries.get(id));
    }

    /// 按实例身份查找注册 ID。未注册的对象不能写入存档或数据包。
    public synchronized Identifier id(T entry) {
        Identifier id = this.ids.get(entry);
        if (id == null) {
            throw new IllegalArgumentException("未注册的存储扩展：" + entry);
        }
        return id;
    }

    /// 获取按注册顺序排列的不可变快照，后续注册不改变已有快照。
    public synchronized List<T> values() {
        return List.copyOf(this.entries.values());
    }

    /// 只传输完整 ID。接收端缺少该扩展时拒绝解码，避免执行错误的存取操作。
    public StreamCodec<ByteBuf, T> streamCodec() {
        return Identifier.STREAM_CODEC.map(id -> this.find(id).orElseThrow(() -> new DecoderException("未知存储扩展：" + id)), this::id);
    }
}
