package io.github.ctorres345.hemisphere.core.ftp.engine

import org.apache.ftpserver.ftplet.Authentication
import org.apache.ftpserver.ftplet.AuthenticationFailedException
import org.apache.ftpserver.ftplet.User
import org.apache.ftpserver.ftplet.UserManager
import org.apache.ftpserver.usermanager.UsernamePasswordAuthentication
import org.apache.ftpserver.usermanager.impl.BaseUser
import org.apache.ftpserver.usermanager.impl.ConcurrentLoginPermission
import java.security.MessageDigest

/** The server's one user. There is no anonymous one, and none can be added. */
internal class SingleUser(
    private val name: String,
    private val password: String,
    idleSeconds: Int,
) : UserManager {
    // It holds no password, so nothing in FtpServer can show it.
    private val user =
        BaseUser().also {
            it.name = name
            it.maxIdleTime = idleSeconds
            // The number of connections is limited before the login (FtpEngine.admit).
            it.authorities = listOf(ConcurrentLoginPermission(0, 0))
        }

    /** Takes as long for a wrong name as for a wrong password, and for one that is right at the start. */
    override fun authenticate(authentication: Authentication): User {
        val login = authentication as? UsernamePasswordAuthentication
        val isName = isSame(login?.username, name)
        val isPassword = isSame(login?.password, password)
        if (!(isName and isPassword)) throw AuthenticationFailedException()
        return user
    }

    private fun isSame(
        given: String?,
        expected: String,
    ): Boolean = MessageDigest.isEqual(given.orEmpty().encodeToByteArray(), expected.encodeToByteArray())

    override fun getUserByName(username: String): User? = user.takeIf { username == name }

    override fun getAllUserNames(): Array<String> = arrayOf(name)

    override fun doesExist(username: String): Boolean = username == name

    override fun getAdminName(): String = name

    override fun isAdmin(username: String): Boolean = false

    override fun delete(username: String): Unit = throw UnsupportedOperationException()

    override fun save(user: User): Unit = throw UnsupportedOperationException()
}
