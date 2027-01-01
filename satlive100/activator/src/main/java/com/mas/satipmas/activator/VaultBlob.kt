package com.mas.satipmas.activator

/**
 * المفتاح الخاص (ECDSA P-256) مشفَّراً بنفس الصيغة الموجودة في أداة HTML:
 * PBKDF2-HMAC-SHA256 بعدد 250000 دورة، ثم AES-256-GCM.
 * النص المشفَّر هو JWK للمفتاح الخاص. لا يُفكّ إلا بكلمة السر ولا يُحفظ في أي مكان.
 */
internal object VaultBlob {
    const val VERSION = 1
    const val ITERATIONS = 250000
    const val SALT_B64 = "jeRsiux5vQemFN7dtMpcwg=="
    const val IV_B64 = "cBmWkAc/jfTg6czF"
    const val CT_B64 = "RuMhuINwrtjEEXEJbLGOjWb8Ltt/pD/nu4DyrKqSM/MIHtyQx2hjhRpfZHNcFyK6ku7phqKii9cegHg5X3BG15YN8cvmImWsoiDYnQHVPmxoRpO91zR5RwsaHfczEF+KNvYOKVfgQGLHBr3AlYPhsT+5ngi2Zu+h7zdWTJFrIuMKuecl9kPm02DFXIDYjGtGP6orP6feQ5rjnfh01ue2mg/i2X8TfWKVkaxSUL8phIyIDKv3cpT6rsqL6MSYVS8RdsX1EKJky/GDUk1cLhveNCHxR8o41B7dLFqkmA0y"
}
