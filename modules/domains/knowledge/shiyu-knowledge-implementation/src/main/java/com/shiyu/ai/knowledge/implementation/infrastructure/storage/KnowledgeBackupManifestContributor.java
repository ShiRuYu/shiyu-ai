package com.shiyu.ai.knowledge.implementation.infrastructure.storage;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeSpaceRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

/**
 * 备份清单贡献者：为存储备份清单贡献知识域的索引激活状态，逐个活跃空间输出一行
 * {@code knowledge.activeIndex.<租户>.<空间>=<激活索引版本>}，供恢复时核对索引版本。
 */
@Component
@RequiredArgsConstructor
public class KnowledgeBackupManifestContributor implements BackupManifestContributor {

    /**
     * 空间仓储：枚举全部活跃空间及其激活索引版本。
     */
    private final KnowledgeSpaceRepository repository;

    /**
     * 生成知识域备份清单片段：每个活跃空间一行
     * {@code knowledge.activeIndex.<租户标识>.<空间标识>=<激活索引版本>}，未激活索引的空间版本为空串。
     *
     * @return 多行清单文本，无活跃空间时为空串
     */
    @Override
    public String contribute() {
        StringBuilder manifest = new StringBuilder();
        for (KnowledgeSpaceBO space : repository.findAllActiveSpaces()) {
            manifest.append("knowledge.activeIndex.")
                    .append(space.getTenantId())
                    .append('.')
                    .append(space.getId())
                    .append('=')
                    .append(
                            space.getActiveIndexVersion() == null
                                    ? ""
                                    : space.getActiveIndexVersion())
                    .append('\n');
        }
        return manifest.toString();
    }
}
