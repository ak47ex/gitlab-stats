package com.suenara.gitlabstats.util

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

open class EnumAsIntSerializer<T : Enum<*>>(
    serialName: String,
    val serialize: (value: T) -> Int,
    val deserialize: (value: Int) -> T
) : KSerializer<T> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor(serialName, PrimitiveKind.INT)

    override fun serialize(encoder: Encoder, value: T) = encoder.encodeInt(serialize(value))

    override fun deserialize(decoder: Decoder): T = deserialize(decoder.decodeInt())
}