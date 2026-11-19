package com.evcharging.security;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface IdentityQueryMapper {
    IdentityRows.SessionRow selectSession(@Param("accountId") long accountId);

    IdentityRows.SessionRow selectSessionByUsername(@Param("username") String username);
}
