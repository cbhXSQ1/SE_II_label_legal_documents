package com.seii.legal.data.repository;

import com.seii.legal.common.enums.LoginUser;
import java.util.Optional;

public interface SessionRepository {
    String save(LoginUser user);

    Optional<LoginUser> findByCredential(String credential);

    void delete(String credential);

    /** 撤销该账号全部会话；修改密码后调用，所有设备都要重新登录。 */
    default int deleteByAccount(String accountId) {
        return 0;
    }

    default int deleteExpired() {
        return 0;
    }
}
