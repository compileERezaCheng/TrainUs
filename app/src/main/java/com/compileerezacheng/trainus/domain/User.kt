package com.compileerezacheng.trainus.domain

data class User(val id: String, val displayName: String) {
    init {
        require(id.isNotBlank()) { "User ID must not be blank" }
        require(displayName.isNotBlank()) { "Display name must not be blank" }
    }
}
