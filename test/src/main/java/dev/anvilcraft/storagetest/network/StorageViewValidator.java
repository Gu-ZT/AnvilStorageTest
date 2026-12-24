package dev.anvilcraft.storagetest.network;

import dev.anvilcraft.lib.v2.rpc.IRemoteCallableValidator;
import dev.anvilcraft.storagetest.StorageMenu;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.lang.reflect.Method;

/// RPC 仅下发只读页面。关闭菜单或切换容器后，迟到的响应不再生效。
public final class StorageViewValidator implements IRemoteCallableValidator {
    /// 创建只读视图 RPC 校验器。
    public StorageViewValidator() {
    }

    @Override
    public boolean validate(IPayloadContext context, Method method, Object[] arguments) {
        return context.flow().isClientbound()
            && arguments.length == 1 && arguments[0] instanceof StorageView view
            && context.player().containerMenu instanceof StorageMenu menu
            && menu.containerId == view.menuId() && view.page().size() == StorageMenu.PAGE_SIZE;
    }
}
