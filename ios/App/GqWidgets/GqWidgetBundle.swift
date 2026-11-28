import WidgetKit
import SwiftUI

/// Home screen widgets (approved designs A, B and C). iPhone and iPad, iOS 17 or later.
@main
struct GqWidgetBundle: WidgetBundle {
    var body: some Widget {
        GqContinueWidget()
        GqPlayerWidget()
        GqVerseWidget()
    }
}
