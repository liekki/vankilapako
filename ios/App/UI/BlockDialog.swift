import SwiftUI

/// Opens the dialog. Looks the same when it can't be used, so that it doesn't flicker on every guess.
struct OpenBlockButton: View {
    let blocks: BlockModel
    let enabled: Bool

    var body: some View {
        if blocks.known {
            Button { if enabled { Task { await blocks.open() } } } label: {
                Group {
                    if let block = blocks.block { Text("SELLIOSASTO \(block.name)") } else { Text("Liity selliosastoon") }
                }
                .font(.pixel(22))
                .padding(.horizontal, 12)
                .frame(minHeight: 44)
                .background(Block(color: .night))
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("openBlock")
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.top, 12)
        }
    }
}

struct BlockDialog: View {
    @Bindable var blocks: BlockModel
    @FocusState private var nameFocused: Bool

    var body: some View {
        VStack(spacing: 14) {
            switch blocks.step {
            case .start: start
            case .name(let target): name(target)
            case .members: if let block = blocks.block { members(block) }
            case .settings(let confirming): settings(confirming)
            case nil: EmptyView()
            }
        }
        .multilineTextAlignment(.center)
        .padding(20)
        .frame(maxWidth: .infinity)
        .background(Block(color: .night.opacity(1)))
        .padding(20)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .foregroundStyle(Color.paper)
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        .onChange(of: blocks.problem) { _, problem in
            if let problem { AccessibilityNotification.Announcement(String(localized: problem.text)).post() }
        }
    }

    // MARK: Steps

    private var start: some View {
        FittingScroll {
            VStack(spacing: 14) {
                heading(Text("Liity koodilla"))
                field($blocks.code, "Liittymiskoodi", id: "code")
                    .textInputAutocapitalization(.characters)
                    .onSubmit { Task { await blocks.submitCode() } }
                problem
                action("Jatka", .correct, enabled: BlockInput.code(blocks.code) != nil) { await blocks.submitCode() }
                Text("tai").font(.pixel(22))
                action("Perusta oma selliosasto", .steel) { blocks.startCreating() }
                plain("Sulje") { blocks.close() }
            }
            .padding(6) // Room for the shadows, which the scroll view would cut off.
        }
    }

    private func name(_ target: BlockModel.Target?) -> some View {
        FittingScroll {
            VStack(spacing: 14) {
                if let target { heading(Text("SELLIOSASTO \(target.blockName)")) }
                Text("Mikä on nimesi?").font(.pixel(28))
                field($blocks.name, "Mikä on nimesi?", id: "name")
                    .textInputAutocapitalization(.words)
                    .focused($nameFocused)
                    .onSubmit { Task { await blocks.submitName() } }
                if blocks.problem == nil { Text("2–8 kirjainta").font(.pixel(20)) } else { problem }
                action("Valmis", .correct, enabled: BlockInput.name(blocks.name) != nil) { await blocks.submitName() }
                plain("Peruuta") { blocks.back() }.disabled(blocks.busy)
            }
            .padding(6)
        }
        .onAppear { nameFocused = true }
    }

    @ViewBuilder
    private func members(_ block: CellBlock) -> some View {
        heading(Text("SELLIOSASTO \(block.name)"))
            .padding(.horizontal, 44)
            .frame(maxWidth: .infinity, minHeight: 44)
            .overlay(alignment: .topTrailing) {
                Button { blocks.openSettings() } label: {
                    Gear().fill(Color.paper).frame(width: 27, height: 27)
                        .frame(width: 44, height: 44).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Asetukset")
                .accessibilityIdentifier("settings")
            }
        FittingScroll {
            VStack(alignment: .leading, spacing: 12) {
                ForEach(block.members, id: \.name) { row($0, goal: block.goal) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        VStack(spacing: 0) {
            Text("Liittymiskoodi").font(.pixel(20))
            Text(block.code).font(.pixel(44)).foregroundStyle(Color.gold)
                .speechSpellsOutCharacters()
                .accessibilityIdentifier("blockCode")
        }
        ShareLink(item: String(localized: "Liity selliosastooni \(block.name) Vankilapako-pelissä! Koodi: \(block.code)")) {
            Text("Jaa koodi").frame(maxWidth: .infinity)
        }
        .buttonStyle(BlockButton(color: .correct))
        action("Sulje", .steel, always: true) { blocks.close() }
    }

    @ViewBuilder
    private func settings(_ confirmingLeave: Bool) -> some View {
        heading(Text("Asetukset"))
        if confirmingLeave {
            Text("Haluatko varmasti poistua?").font(.pixel(24))
            problem
            action("Poistu", .cardRed) { await blocks.leave() }
            action("Peruuta", .steel) { blocks.back() }
        } else {
            action("Poistu selliosastosta", .steel) { blocks.askToLeave() }
            action("Takaisin", .steel) { blocks.back() }
        }
    }

    private func row(_ member: Member, goal: Int) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Group {
                if member.you { Text("\(member.name) (sinä)") } else { Text(verbatim: member.name) }
            }
            .font(.pixel(27))
            Group {
                switch member.status {
                case .notStarted: Text("Ei ole vielä yrittänyt").foregroundStyle(Color.paper.opacity(0.65))
                case .playing: Text("Pako kesken, paras putki \(member.bestStreak)/\(goal)")
                case .out: Text("Jäi kiinni tasolla \(member.bestStreak)").foregroundStyle(Color.caught)
                case .escaped: Text("Karkasi!").foregroundStyle(Color.gold)
                }
            }
            .font(.pixel(21))
        }
        .multilineTextAlignment(.leading)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("member")
    }

    // MARK: Pieces

    private func heading(_ text: Text) -> some View {
        text.font(.pixel(34)).accessibilityAddTraits(.isHeader)
    }

    @ViewBuilder
    private var problem: some View {
        if let problem = blocks.problem {
            Text(problem.text).font(.pixel(22)).foregroundStyle(Color.caught).accessibilityIdentifier("blockProblem")
        }
    }

    private func field(_ text: Binding<String>, _ label: LocalizedStringKey, id: String) -> some View {
        TextField("", text: text)
            .font(.pixel(34))
            .autocorrectionDisabled()
            .submitLabel(.done)
            .tint(.gold)
            .padding(.horizontal, 16)
            .frame(minHeight: 58)
            .background(Block(color: .cardBlack))
            .accessibilityLabel(label)
            .accessibilityIdentifier(id)
    }

    private func action(
        _ title: LocalizedStringKey, _ color: Color, enabled: Bool = true, always: Bool = false, _ work: @escaping () async -> Void
    ) -> some View {
        let usable = always || (enabled && !blocks.busy)
        return Button { Task { await work() } } label: { Text(title).frame(maxWidth: .infinity) }
            .buttonStyle(BlockButton(color: color))
            .disabled(!usable)
            .opacity(usable ? 1 : 0.4)
    }

    private func plain(_ title: LocalizedStringKey, _ work: @escaping () -> Void) -> some View {
        Button(action: work) { Text(title).font(.pixel(21)).frame(minHeight: 44).contentShape(Rectangle()) }
            .buttonStyle(.plain)
    }
}

private extension BlockModel.Problem {
    var text: LocalizedStringResource {
        switch self {
        case .offline: "Ei yhteyttä"
        case .unknownCode: "Koodilla ei löydy selliosastoa"
        case .nameTaken: "Nimi on jo käytössä"
        case .blockFull: "Selliosasto on täynnä"
        }
    }
}

/// Scrolls only when there isn't room for everything, and otherwise is as tall as its content.
private struct FittingScroll<Content: View>: View {
    @ViewBuilder let content: Content
    @State private var height: CGFloat = 0

    var body: some View {
        ScrollView {
            content.onGeometryChange(for: CGFloat.self, of: \.size.height) { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .frame(maxHeight: height)
    }
}
