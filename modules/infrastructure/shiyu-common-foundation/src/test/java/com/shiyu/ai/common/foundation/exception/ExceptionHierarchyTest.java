package com.shiyu.ai.common.foundation.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.shiyu.ai.common.foundation.exception.base.BaseException;
import com.shiyu.ai.common.foundation.exception.file.FileException;

import org.junit.jupiter.api.Test;

/**
 * 验证异常体系收敛后的结构：全仓业务异常只有 {@link BaseBizException} 一个根，
 * {@link ServiceException}、{@link UtilException}、{@link BaseException} 都是它的分支。
 */
class ExceptionHierarchyTest {

    @Test
    void serviceExceptionIsTheBusinessRootWithMessageAndCode() {
        ServiceException exception = new ServiceException("知识点不存在", 2001);

        assertThat(exception).isInstanceOf(BaseBizException.class);
        assertThat(exception).isInstanceOf(RuntimeException.class);
        assertThat(exception.getMessage()).isEqualTo("知识点不存在");
        assertThat(exception.getCode()).isEqualTo(2001);
    }

    @Test
    void serviceExceptionWithoutCodeHasNullCode() {
        ServiceException exception = new ServiceException("当前租户或用户上下文不存在");

        assertThat(exception.getCode()).isNull();
        assertThat(exception.getMessage()).isEqualTo("当前租户或用户上下文不存在");
    }

    @Test
    void serviceExceptionKeepsCause() {
        RuntimeException cause = new RuntimeException("boom");
        ServiceException exception = new ServiceException("包装异常", cause);

        assertThat(exception.getCause()).isSameAs(cause);
        assertThat(exception.getMessage()).isEqualTo("包装异常");
    }

    @Test
    void baseBizExceptionDetailMessageIsOptionalDiagnostic() {
        ServiceException exception = new ServiceException("业务异常");
        exception.setDetailMessage("诊断详情");

        assertThat(exception.getDetailMessage()).isEqualTo("诊断详情");
        assertThat(new ServiceException("业务异常").getDetailMessage()).isNull();
    }

    @Test
    void utilExceptionIsNowABusinessException() {
        UtilException fromMessage = new UtilException("参数不符合规范，不能进行查询");
        RuntimeException cause = new RuntimeException("root");
        UtilException fromCause = new UtilException(cause);
        UtilException fromBoth = new UtilException("包装", cause);

        assertThat(fromMessage).isInstanceOf(BaseBizException.class);
        assertThat(fromMessage.getMessage()).isEqualTo("参数不符合规范，不能进行查询");
        assertThat(fromMessage.getCode()).isNull();
        assertThat(fromCause.getMessage()).isEqualTo("root");
        assertThat(fromCause.getCause()).isSameAs(cause);
        assertThat(fromBoth.getMessage()).isEqualTo("包装");
        assertThat(fromBoth.getCause()).isSameAs(cause);
    }

    @Test
    void baseExceptionIsABusinessExceptionWithNullIntegerCode() {
        BaseException exception = new BaseException("file", "文件过大");

        assertThat(exception).isInstanceOf(BaseBizException.class);
        assertThat(exception.getCode()).isNull();
        assertThat(exception.getModule()).isEqualTo("file");
        // 无消息码时直接返回默认消息，不触碰消息源。
        assertThat(exception.getMessage()).isEqualTo("文件过大");
    }

    @Test
    void baseExceptionKeepsMessageCodeAndModule() {
        BaseException exception =
                new BaseException("file", "file.size.limit", new Object[] {1024}, "文件过大");

        assertThat(exception.getMessageCode()).isEqualTo("file.size.limit");
        assertThat(exception.getModule()).isEqualTo("file");
        assertThat(exception.getArgs()).containsExactly(1024);
        assertThat(exception.getDefaultMessage()).isEqualTo("文件过大");
    }

    @Test
    void fileExceptionIsPartOfTheSameHierarchy() {
        FileException exception = new FileException("file.size.limit", new Object[] {1024});

        assertThat(exception).isInstanceOf(BaseException.class);
        assertThat(exception).isInstanceOf(BaseBizException.class);
        assertThat(exception.getMessageCode()).isEqualTo("file.size.limit");
        assertThat(exception.getModule()).isEqualTo("file");
    }
}
