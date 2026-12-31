import SwiftUI

/// Text and buttons on top of the scene.
struct GameOverlay: View {
    let model: GameModel
    let blocks: BlockModel
    let push: PushModel

    var body: some View {
        VStack(spacing: 0) {
            if let state = model.state, model.phase != .loading, model.phase != .loadFailed {
                if model.phase == .finished {
                    ending(state)
                } else {
                    playing(state)
                }
            } else {
                opening
            }
        }
        .padding(.horizontal, 20)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        #if DEBUG
        .overlay(alignment: .topTrailing) {
            if ProcessInfo.processInfo.environment["PLAYTHROUGH_HIDE_RESET"] != "1" {
                resetButton
            }
        }
        #endif
        .foregroundStyle(Color.paper)
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }

    // MARK: Screens

    private var opening: some View {
        Group {
            title
            Spacer()
            if model.phase == .loadFailed {
                offline.padding(.bottom, 16)
            } else {
                ProgressView().tint(.paper).accessibilityLabel("Ladataan").padding(.bottom, 32)
            }
        }
    }

    @ViewBuilder
    private func playing(_ state: GameState) -> some View {
        if model.phase == .intro {
            title
            if model.message == .newDay { banner("Uusi päivä, uusi pakka", .steel).padding(.top, 12) }
            Spacer()
            Button("Ohita") { model.skipIntro() }
                .buttonStyle(BlockButton(color: .steel))
                .fixedSize()
                .padding(.bottom, 16)
        } else {
            status(state)
            OpenBlockButton(blocks: blocks, enabled: model.phase == .ready)
            Spacer()
            message.padding(.bottom, 16)
            if case .retry = model.phase {
                offline.padding(.bottom, 16)
            } else {
                choices.padding(.bottom, 16)
            }
        }
    }

    private func ending(_ state: GameState) -> some View {
        VStack(spacing: 0) {
            // Takes up the streak panel's room, so that the cell block button stays where it was.
            status(state).hidden()
            OpenBlockButton(blocks: blocks, enabled: true)
            Spacer()
            VStack(spacing: 14) {
                VStack(spacing: 14) {
                    if state.status == .escaped {
                        Text("Vapaa!").font(.pixel(70)).foregroundStyle(Color.gold)
                    } else {
                        Text("Kortit eivät enää riitä. Uusi yritys huomenna.").font(.pixel(32))
                    }
                    Text("Paot: \(state.escapes)").font(.pixel(30)).accessibilityIdentifier("escapes")
                    if let countdown = model.countdown {
                        TimelineView(.periodic(from: .now, by: 1)) { context in
                            Text("Uusi pakka \(countdown.text(at: context.date))").font(.pixel(25))
                        }
                    }
                }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("ending")
                if push.available, blocks.block != nil { PushButton(push: push) }
            }
            .multilineTextAlignment(.center)
            .padding(20)
            .frame(maxWidth: .infinity)
            .background(Block(color: .night))
        }
        .padding(.bottom, 24)
    }

    // MARK: Pieces

    #if DEBUG
    /// Below the streak panel, in the corner.
    private var resetButton: some View {
        Button { Task { await model.reset() } } label: {
            Text(verbatim: "Nollaa").font(.pixel(20))
                .padding(.horizontal, 12)
                .frame(minHeight: 44)
                .background(Block(color: .night))
        }
        .buttonStyle(.plain)
        .disabled(!model.canReset)
        .opacity(model.canReset ? 1 : 0.4)
        .accessibilityIdentifier("reset")
        .padding(.top, 112)
        .padding(.trailing, 20)
    }
    #endif

    private var title: some View {
        Text("Vankilapako").font(.pixel(58)).minimumScaleFactor(0.5).lineLimit(1)
            .shadow(color: .black, radius: 0, x: 3, y: 3)
            .padding(.top, 28)
    }

    private func status(_ state: GameState) -> some View {
        VStack(spacing: 8) {
            HStack {
                Text("Putki \(state.streak)/\(state.goal)").font(.pixel(32)).accessibilityIdentifier("streak")
                Spacer()
                Text("Kortteja jäljellä \(state.cardsLeft)").font(.pixel(22)).accessibilityIdentifier("cardsLeft")
            }
            HStack(spacing: 4) {
                ForEach(0..<state.goal, id: \.self) { i in
                    Rectangle().fill(i < state.streak ? Color.gold : Color.paper.opacity(0.2)).frame(height: 8)
                }
            }
            .accessibilityHidden(true)
        }
        .padding(12)
        .background(Block(color: .night))
        .padding(.top, 12)
    }

    @ViewBuilder
    private var message: some View {
        switch model.message {
        case .correct: banner("Oikein!", .correct)
        case .wrong: banner("Väärin! Takaisin alkuun.", .cardRed)
        case .newDay: banner("Uusi päivä, uusi pakka", .steel)
        case nil: EmptyView()
        }
    }

    private func banner(_ text: LocalizedStringKey, _ color: Color) -> some View {
        Text(text).font(.pixel(28))
            .multilineTextAlignment(.center)
            .padding(.horizontal, 16).padding(.vertical, 10)
            .background(Block(color: color))
            .accessibilityIdentifier("message")
    }

    private var choices: some View {
        HStack(spacing: 16) {
            choice("Punainen", .red, .cardRed)
            choice("Musta", .black, .cardBlack)
        }
        .disabled(model.phase != .ready)
    }

    private func choice(_ title: LocalizedStringKey, _ color: CardColor, _ fill: Color) -> some View {
        let lit = switch model.phase {
        case .waiting(let guess): guess.color == color
        default: color == .red ? model.dragOffset < -0.05 : model.dragOffset > 0.05
        }
        return Button { Task { await model.choose(color) } } label: {
            HStack(spacing: 8) {
                if color == .red { Text(verbatim: "◀").font(.system(size: 14)).accessibilityHidden(true) }
                Text(title)
                if color == .black { Text(verbatim: "▶").font(.system(size: 14)).accessibilityHidden(true) }
            }
            .frame(maxWidth: .infinity)
        }
        .buttonStyle(BlockButton(color: fill, lit: lit))
        .accessibilityIdentifier(color.rawValue)
    }

    private var offline: some View {
        VStack(spacing: 14) {
            Text("Ei yhteyttä").font(.pixel(30))
            Button("Yritä uudelleen") { Task { await model.retry() } }
                .buttonStyle(BlockButton(color: .steel))
        }
        .padding(20)
        .background(Block(color: .night))
    }
}

private struct PushButton: View {
    let push: PushModel

    var body: some View {
        VStack(spacing: 14) {
            if push.offline { Text("Ei yhteyttä").font(.pixel(20)).foregroundStyle(Color.caught) }
            Button { Task { if await !push.toggle() { ApplePhone.shared.openSettings() } } } label: {
                HStack(spacing: 12) {
                    Group { if push.on { Text("Ilmoitukset: päällä") } else { Text("Ilmoitukset: pois") } }.font(.pixel(21))
                    CheckBox(checked: push.on).frame(width: 22, height: 22)
                }
                .padding(.horizontal, 14)
                .frame(minHeight: 46)
                .background(Block(color: .steel))
            }
            .buttonStyle(.plain)
            .disabled(push.busy)
            .opacity(push.busy ? 0.4 : 1)
            .accessibilityAddTraits(.isToggle)
            .accessibilityIdentifier("push")
        }
        .onChange(of: push.offline) { _, offline in
            if offline { AccessibilityNotification.Announcement(String(localized: "Ei yhteyttä")).post() }
        }
    }
}

/// A square of pixels, with a cross of pixels when checked.
private struct CheckBox: View {
    let checked: Bool

    var body: some View {
        Canvas { context, size in
            let pixel = size.width / 11
            func dot(_ x: Int, _ y: Int, _ side: Int, _ color: Color) {
                let place = CGRect(x: Double(x) * pixel, y: Double(y) * pixel, width: Double(side) * pixel, height: Double(side) * pixel)
                context.fill(Path(place), with: .color(color))
            }
            dot(0, 0, 11, .paper)
            dot(1, 1, 9, .cardBlack)
            guard checked else { return }
            for i in 2...7 {
                dot(i, i, 2, .gold)
                dot(9 - i, i, 2, .gold)
            }
        }
        .accessibilityHidden(true)
    }
}
