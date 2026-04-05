package com.suenara.gitlabstats

import com.suenara.gitlabstats.network.GitlabApi
import com.suenara.gitlabstats.repository.commit.CommitRemoteSource
import com.suenara.gitlabstats.repository.commit.CommitRepository
import com.suenara.gitlabstats.repository.discussion.DiscussionLocalSource
import com.suenara.gitlabstats.repository.discussion.DiscussionRemoteSource
import com.suenara.gitlabstats.repository.discussion.DiscussionRepository
import com.suenara.gitlabstats.repository.event.UserEventRemoteSource
import com.suenara.gitlabstats.repository.event.UserEventRepository
import com.suenara.gitlabstats.repository.group.GroupDataMapper
import com.suenara.gitlabstats.repository.group.GroupLocalSource
import com.suenara.gitlabstats.repository.group.GroupRemoteSource
import com.suenara.gitlabstats.repository.group.GroupRepository
import com.suenara.gitlabstats.repository.mergerequest.ApprovalLocalSource
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestLocalSource
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRemoteSource
import com.suenara.gitlabstats.repository.mergerequest.MergeRequestRepository
import com.suenara.gitlabstats.repository.note.NoteRemoteSource
import com.suenara.gitlabstats.repository.note.NoteRepository
import com.suenara.gitlabstats.repository.project.ProjectDataMapper
import com.suenara.gitlabstats.repository.project.ProjectLocalSource
import com.suenara.gitlabstats.repository.project.ProjectRemoteSource
import com.suenara.gitlabstats.repository.project.ProjectRepository
import com.suenara.gitlabstats.repository.user.UserDataMapper
import com.suenara.gitlabstats.repository.user.UserLocalSource
import com.suenara.gitlabstats.repository.user.UserRemoteSource
import com.suenara.gitlabstats.repository.user.UserRepository
import com.suenara.gitlabstats.storage.Box

class RepositoryFactory(private val api: GitlabApi) {

    val userRepository: UserRepository
        get() {
            val localUserSource = UserLocalSource(Box.userStore(), UserDataMapper())
            val remoteUserSource = UserRemoteSource(api)
            return UserRepository(localUserSource, remoteUserSource)
        }

    val projectRepository: ProjectRepository
        get() {
            val localProjectSource = ProjectLocalSource(Box.projectStore(), ProjectDataMapper())
            val remoteProjectSource = ProjectRemoteSource(api)
            return ProjectRepository(localProjectSource, remoteProjectSource)
        }

    val groupRepository: GroupRepository
        get() {
            val localGroupSource = GroupLocalSource(Box.groupStore(), GroupDataMapper())
            val remoteGroupSource = GroupRemoteSource(api)
            return GroupRepository(localGroupSource, remoteGroupSource)
        }

    val mergeRequestRepository: MergeRequestRepository
        get() = MergeRequestRepository(
            remoteSource = MergeRequestRemoteSource(api),
            localSource = MergeRequestLocalSource.create(),
            approvalLocalSource = ApprovalLocalSource.create()
        )

    val noteRepository: NoteRepository
        get() = NoteRepository(NoteRemoteSource(api))

    val userEventRepository: UserEventRepository
        get() = UserEventRepository(UserEventRemoteSource(api))

    val commitRepository: CommitRepository
        get() = CommitRepository(CommitRemoteSource(api))

    val discussionRepository: DiscussionRepository
        get() = DiscussionRepository(
            remoteSource = DiscussionRemoteSource(api),
            localSource = DiscussionLocalSource.create()
        )

}