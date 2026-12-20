import Foundation
import Shared
import XCTest

@testable import MobileCore

final class MobileSyncLoggingTests: XCTestCase {
  func testMapsEveryKotlinSeverityBothWays() {
    for kotlin in Shared.MobileSyncLogSeverity.entries {
      let swift = MobileCore.MobileSyncLogSeverity(kotlin)
      XCTAssertEqual("\(swift)", kotlin.name.lowercased())
      XCTAssertEqual(swift.kotlinSeverity, kotlin)
    }
  }

  func testMapsEveryLogDetailToKotlin() {
    let swift: [MobileCore.MobileSyncLogDetail] = [.safe, .full]
    XCTAssertEqual(swift.map(\.kotlinDetail), Shared.MobileSyncLogDetail.entries)
  }
}
