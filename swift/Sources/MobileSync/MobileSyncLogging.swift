import Foundation
internal import Shared

/// How severe a MobileSync log is, from least to most.
public enum MobileSyncLogSeverity: Hashable, Sendable {
  case verbose
  case debug
  case info
  case warn
  case error
  case assert
}

/// How much MobileSync logs at `debug` and below. At `info` and above, both produce the same logs.
public enum MobileSyncLogDetail: Hashable, Sendable {
  /// No user content, credentials or server text: HTTP calls log only the method, route, status, time
  /// and failure type, and an error logs only its type. The default.
  case safe
  /// For a private recording the user agreed to, at `debug` or below. Adds sync request and response
  /// bodies, including note text and any new fields, the profile's name and email, response headers
  /// such as gateway request IDs, OAuth error codes and stack traces for selected failures.
  /// Credentials stay out.
  case full
}

/// Receives MobileSync's logs, possibly from several threads at once.
///
/// With ``MobileSyncLogDetail/full``, write each message whole: one batch of notes can run past
/// 180,000 characters. Keep that sink out of crash reports and the system log.
public protocol MobileSyncLogSink: Sendable {
  func log(severity: MobileSyncLogSeverity, tag: String, message: String)
}

/// Chooses where MobileSync's logs go. Until configured, they go to the platform log.
public enum MobileSyncLogging {
  /// Sends MobileSync's logs at `minSeverity` or above to `sink`, with `detail` at `debug` and below.
  ///
  /// Call it before ``MobileSyncGraph/shared(environment:clientID:clientSecret:)`` to capture startup.
  /// Calling it again takes effect at once, including for requests in flight. To end a
  /// ``MobileSyncLogDetail/full`` recording, call it again with ``MobileSyncLogDetail/safe``, including
  /// on sign-out. Messages already being written to the previous sink can still arrive there.
  public static func configure(
    sink: some MobileSyncLogSink,
    minSeverity: MobileSyncLogSeverity,
    detail: MobileSyncLogDetail = .safe
  ) {
    Shared.MobileSyncLogging.shared.configure(
      sink: KotlinLogSink(sink),
      minSeverity: minSeverity.kotlinSeverity,
      detail: detail.kotlinDetail
    )
  }
}

// MARK: - Kotlin mapping

final class KotlinLogSink: NSObject, Shared.MobileSyncLogSink {
  init(_ sink: some MobileSyncLogSink) {
    self.sink = sink
  }

  func log(severity: Shared.MobileSyncLogSeverity, tag: String, message: String) {
    sink.log(severity: MobileSyncLogSeverity(severity), tag: tag, message: message)
  }

  private let sink: any MobileSyncLogSink
}

extension MobileSyncLogSeverity {
  init(_ severity: Shared.MobileSyncLogSeverity) {
    switch severity {
    case .verbose: self = .verbose
    case .debug: self = .debug
    case .info: self = .info
    case .warn: self = .warn
    case .error: self = .error
    case .assert: self = .assert
    // Logging never crashes; an unknown severity logs as info.
    default: self = .info
    }
  }

  var kotlinSeverity: Shared.MobileSyncLogSeverity {
    switch self {
    case .verbose: .verbose
    case .debug: .debug
    case .info: .info
    case .warn: .warn
    case .error: .error
    case .assert: .assert
    }
  }
}

extension MobileSyncLogDetail {
  var kotlinDetail: Shared.MobileSyncLogDetail {
    switch self {
    case .safe: .safe
    case .full: .full
    }
  }
}
