package io.github.gitbucket.ci.model

import scala.language.postfixOps

trait CIConfigComponent { self: gitbucket.core.model.Profile =>
  import profile.api._
  import self._

  lazy val CIConfigs = TableQuery[CIConfigs]

  class CIConfigs(tag: Tag) extends Table[CIConfig](tag, "CI_CONFIG") {
    val userName = column[String]("USER_NAME", O PrimaryKey)
    val repositoryName = column[String]("REPOSITORY_NAME")
    val buildType = column[String]("BUILD_TYPE")
    val buildScript = column[String]("BUILD_SCRIPT")
    val notification = column[Boolean]("NOTIFICATION")
    val skipWords = column[String]("SKIP_WORDS")
    val runWords = column[String]("RUN_WORDS")
    val buildForkPullRequests = column[Boolean]("BUILD_FORK_PULL_REQUESTS")
    val buildOnMergeOnly = column[Boolean]("BUILD_ON_MERGE_ONLY")
    val buildOnRelease = column[Boolean]("BUILD_ON_RELEASE")
    val restrictReleasesToAdmins = column[Boolean]("RESTRICT_RELEASES_TO_ADMINS")
    val restrictPrCloseToAdmins = column[Boolean]("RESTRICT_PR_CLOSE_TO_ADMINS")
    val skipBranchPushBuilds = column[Boolean]("SKIP_BRANCH_PUSH_BUILDS")
    val restrictBuildTriggersToAdmins = column[Boolean]("RESTRICT_BUILD_TRIGGERS_TO_ADMINS")
    def * = (userName, repositoryName, buildType, buildScript, notification, skipWords.?, runWords.?, buildForkPullRequests, buildOnMergeOnly, buildOnRelease, restrictReleasesToAdmins, restrictPrCloseToAdmins, skipBranchPushBuilds, restrictBuildTriggersToAdmins) <> (CIConfig.tupled, CIConfig.unapply)
  }
}

case class CIConfig(
  userName: String,
  repositoryName: String,
  buildType: String,
  buildScript: String,
  notification: Boolean,
  skipWords: Option[String],
  runWords: Option[String],
  buildForkPullRequests: Boolean,
  buildOnMergeOnly: Boolean = false,
  buildOnRelease: Boolean = false,
  restrictReleasesToAdmins: Boolean = false,
  restrictPrCloseToAdmins: Boolean = false,
  skipBranchPushBuilds: Boolean = false,
  restrictBuildTriggersToAdmins: Boolean = false
){
  lazy val skipWordsSeq: Seq[String] = skipWords.map(_.split(",").map(_.trim).toSeq).getOrElse(Nil)
  lazy val runWordsSeq: Seq[String] = runWords.map(_.split(",").map(_.trim).toSeq).getOrElse(Nil)

  /**
   * Same-repo branches always build; code from a fork only builds
   * automatically if the repo owner has explicitly opted in.
   */
  def allowsBuild(isFork: Boolean): Boolean = !isFork || buildForkPullRequests

  /**
   * A merged pull request always builds; other pull request events (opened, commented on) build
   * unless this repository only builds merged pull requests.
   */
  def allowsPullRequestBuild(isMergeRequest: Boolean): Boolean = isMergeRequest || !buildOnMergeOnly
}
