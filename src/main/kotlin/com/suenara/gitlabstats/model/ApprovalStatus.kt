package com.suenara.gitlabstats.model

import com.suenara.gitlabstats.JsonFactory
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonObject

@Serializable
data class ApprovalStatus(
    @SerialName("id") val id: Long,
    @SerialName("iid") val iid: Long,
    @SerialName("project_id") val projectId: Long,
    @SerialName("title") val title: String,
    @SerialName("description") val description: String?,
    @SerialName("state") val state: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("merge_status") val mergeStatus: MergeRequest.MergeStatus,
    @SerialName("approvals_required") val approvalsRequired: Int,
    @SerialName("approvals_left") val approvalsLeft: Int,
    @SerialName("approved_by")
    @Serializable(ApprovedBySerializer::class) val approvedBy: List<User>,
)

class ApprovedBySerializer : KSerializer<List<User>> {

    private val listSerializer by lazy { ListSerializer(JsonObject.serializer()) }
    private val userSerializer by lazy { User.serializer() }
    private val json by lazy { JsonFactory() }
    override fun deserialize(decoder: Decoder): List<User> {
        val objects = listSerializer.deserialize(decoder)
        return objects.mapNotNull { jo ->
            jo["user"]?.let {
                json.decodeFromJsonElement(userSerializer, it)
            } ?: throw IllegalArgumentException("Unknown approved by: $jo")
        }
    }

    override val descriptor: SerialDescriptor by lazy {
        buildClassSerialDescriptor("ApprovedBySerializer", listSerializer.descriptor)
    }

    override fun serialize(encoder: Encoder, value: List<User>) {
        value.map {
            JsonObject(
                mapOf("user" to json.encodeToJsonElement(userSerializer, it))
            )
        }.let {
            listSerializer.serialize(encoder, it)
        }
    }
}