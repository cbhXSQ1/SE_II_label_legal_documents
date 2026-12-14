package com.seii.legal.function.dto.profile;

public record ChangePasswordCommand(String oldPassword, String newPassword) {
}
