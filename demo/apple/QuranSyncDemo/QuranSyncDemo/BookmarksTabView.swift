import SwiftUI
import Shared

struct BookmarksTabView: View {
    @ObservedObject var viewModel: SyncViewModel
    let readingBookmarks: [Shared.ReadingBookmark]
    private let slots: [Shared.ReadingBookmarkSlot] = [.teal, .orange, .red]
    
    var body: some View {
        List {
            ForEach(slots, id: \.name) { slot in
                Section(header: Text("\(slot.name.capitalized) Reading Bookmark")) {
                    if let readingBookmark = readingBookmarks.first(where: { $0.slot == slot }),
                       let locationText = readingBookmarkText(readingBookmark) {
                        HStack {
                            Image(systemName: "bookmark.fill")
                                .foregroundColor(.orange)
                            Text(locationText)
                            Spacer()
                            Button(action: {
                                Task {
                                    await viewModel.clearReadingBookmark(slot: slot)
                                }
                            }) {
                                Image(systemName: "trash")
                                    .foregroundColor(.red)
                            }
                            .buttonStyle(BorderlessButtonStyle())
                        }
                    } else {
                        Text("No reading bookmark set.")
                            .foregroundColor(.secondary)
                            .italic()
                    }

                    Button("Random Ayah") {
                        let sura = Shared.QuranActionsUtils().getRandomSura()
                        let ayah = Shared.QuranActionsUtils().getRandomAyah(sura: sura)
                        Task {
                            _ = await viewModel.setAyahReadingBookmark(
                                slot: slot,
                                sura: sura,
                                ayah: ayah
                            )
                        }
                    }
                    Button("Random Page") {
                        let page = Shared.QuranActionsUtils().getRandomPage()
                        Task {
                            _ = await viewModel.setPageReadingBookmark(slot: slot, page: page)
                        }
                    }
                }
            }
        }
    }

    private func readingBookmarkText(_ readingBookmark: Shared.ReadingBookmark) -> String? {
        if let place = readingBookmark.place as? Shared.ReadingBookmarkPlaceAyah {
            return "Surah \(place.sura), Ayah \(place.ayah)"
        }

        if let place = readingBookmark.place as? Shared.ReadingBookmarkPlacePage {
            return "Page \(place.page)"
        }

        return nil
    }
}
