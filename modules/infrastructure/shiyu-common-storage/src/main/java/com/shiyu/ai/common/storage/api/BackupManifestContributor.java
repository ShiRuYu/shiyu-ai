package com.shiyu.ai.common.storage.api;

import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

/**
 * 备份清单贡献者：各存储组件实现此接口，把自身需纳入备份的路径/对象清单以文本片段形式提供给备份清单汇总。
 */
@FunctionalInterface
public interface BackupManifestContributor {

    /**
     * 生成本组件的备份清单片段。
     *
     * @return 清单片段文本；无可备份内容时由实现决定返回空串或占位说明
     */
    String contribute();
}
