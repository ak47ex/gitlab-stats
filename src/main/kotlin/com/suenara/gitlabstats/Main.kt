package com.suenara.gitlabstats

import com.suenara.gitlabstats.model.User
import kotlinx.coroutines.*
import java.util.*

suspend fun main(args: Array<String>) {
    val arguments = ArgumentsParser(args, true)
    val url = requireNotNull(arguments[ArgumentsParser.Argument.URL]) { "\"--url\" or \"-u\" is required!" }
    val privateToken =
        requireNotNull(arguments[ArgumentsParser.Argument.TOKEN]) { "\"--token\" or \"-t\" is required!" }
    val projectId = requireNotNull(arguments[ArgumentsParser.Argument.PROJECT_ID]?.toInt())
    println("Hello World! args: ${arguments.values()}")
    val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + CoroutineName("IO Scope"))
    val mainScope = CoroutineScope(Dispatchers.Main + SupervisorJob() + CoroutineName("Main Scope"))

    val api = GitlabApi(url, privateToken)

    val priorityQueue = PriorityQueue<Reviewer> { a, b ->
        a.approved.compareTo(b.approved) * -1
    }
    (1..1000L).map { userId ->
        ioScope.async {
            val reviewed = api.getApprovesCount(projectId, userId)
                .let { api.execute(it) }
                .headers()[PaginationHeader.TOTAL]!!
                .first()
                .toLong()
            priorityQueue.add(Reviewer(userId, reviewed))
        }
    }.forEach { it.await() }
    repeat(20) {
        val reviewer = priorityQueue.poll()
        val name = api.getUser(reviewer.userId).let { api.executeAs<User>(it) }.name
        println("#${it + 1}: \"${name}\" = ${reviewer.approved}")
    }
}

data class Reviewer(val userId: Long, val approved: Long)