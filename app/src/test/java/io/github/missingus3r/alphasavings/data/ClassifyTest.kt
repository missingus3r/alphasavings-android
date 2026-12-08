package io.github.missingus3r.alphasavings.data

import com.mongodb.MongoTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Test

class ClassifyTest {
    @Test fun unknownHostIsDnsNotIp() {
        val e = MongoTimeoutException("Timed out while waiting for a server. Client view of cluster state is {type=UNKNOWN, servers=[{address=host-que-no-existe.invalid:27017, type=UNKNOWN, state=CONNECTING, exception={com.mongodb.MongoSocketException: host-que-no-existe.invalid}, caused by {java.net.UnknownHostException: Unable to resolve host \"host-que-no-existe.invalid\"}}]")
        assertEquals(FailKind.DNS, MongoGateway.classify(e))
    }

    @Test fun tlsCutIsIpNotAllowed() {
        val e = MongoTimeoutException("Timed out ... exception={com.mongodb.MongoSocketWriteException: Exception sending message}, caused by {javax.net.ssl.SSLHandshakeException: Connection reset}")
        assertEquals(FailKind.IP_NOT_ALLOWED, MongoGateway.classify(e))
    }
}
