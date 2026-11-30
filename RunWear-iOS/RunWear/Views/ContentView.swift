import SwiftUI
import CoreLocation

struct ContentView: View {
    @StateObject private var locationService = LocationService()
    @StateObject private var viewModel = WeatherViewModel()
    @EnvironmentObject var personalStore: PersonalHeroStore
    @State private var showManualLocationPicker = false

    var body: some View {
        ZStack {
            // RW-25: dynamic theme background (light #F5F5F5 / dark #0A0A0A)
            AppTheme.background
                .ignoresSafeArea()

            Group {
                switch locationService.authorizationStatus {
                case .notDetermined:
                    if hasManualWeather {
                        outfitView
                    } else if LaunchGateResolution.showsPermissionGate(
                        status: locationService.authorizationStatus,
                        hasResolvedAuthorization: locationService.hasResolvedAuthorization,
                        hasManualWeather: hasManualWeather
                    ) {
                        LocationPermissionView(
                            onRequestPermission: {
                                locationService.requestPermission()
                            },
                            onSetLocationManually: {
                                showManualLocationPicker = true
                            }
                        )
                    } else {
                        // RW-93: the status is not yet resolved on
                        // this launch — a cold relaunch can read
                        // .notDetermined over a long-granted
                        // permission until the first authorization
                        // callback lands. Show the loading skeleton,
                        // never the gate, on an unproven reading.
                        LoadingView()
                    }
                case .denied, .restricted:
                    if hasManualWeather {
                        outfitView
                    } else {
                        LocationDeniedView(onSetLocationManually: {
                            showManualLocationPicker = true
                        })
                    }
                case .authorizedWhenInUse, .authorizedAlways:
                    // RW-EMU-1: a published location failure in GPS
                    // mode with nothing to show renders the SAME
                    // failure form as onboarding's first-look step
                    // (honest bucket line, Retry through the single
                    // request owner, "Enter a city instead") —
                    // before this, home sat on the loading skeleton
                    // while the error went unconsumed, exactly as
                    // onboarding did. Content still outranks it:
                    // with an outfit on screen the failure never
                    // replaces it.
                    if viewModel.isUsingGPS,
                       viewModel.weatherData == nil,
                       let bucket = locationService.locationFailureBucket {
                        LocationFailureView(
                            bucket: bucket,
                            onRetry: { locationService.ensureFix() },
                            onEnterCity: { showManualLocationPicker = true }
                        )
                    } else {
                    // RW-6.2 precedence (resolved by HomePresentation,
                    // pinned by HomePresentationTests): content
                    // outranks the error. A failed refresh keeps the
                    // outfit on screen — the error becomes a banner
                    // over it inside WeatherOutfitView — and the
                    // full-screen error is reserved for having
                    // nothing to show.
                    switch HomePresentation.resolve(
                        hasContent: viewModel.weatherData != nil && viewModel.recommendation != nil,
                        errorMessage: viewModel.errorMessage
                    ) {
                    case .loading:
                        LoadingView(
                            statusText: FirstLookStep.resolve(
                                hasPlace: locationService.location != nil || !viewModel.isUsingGPS,
                                isWeatherLoading: viewModel.isLoading,
                                hasWeatherData: viewModel.weatherData != nil
                            ).statusText,
                            onEnterCity: { showManualLocationPicker = true }
                        )
                    case .error(let message):
                        ErrorView(message: message) {
                            refreshAppropriate()
                        }
                    case .content:
                        outfitView
                    }
                    }
                @unknown default:
                    LoadingView()
                }
            }
        }
        .tint(AppTheme.primaryColor)
        // The manual-location path out of the permission gates: the
        // picker is reachable BEFORE authorization (it geocodes a
        // typed place; it never needs the device's location), and a
        // manual selection shows the outfit even while authorization
        // is denied/notDetermined — previously those states hard-walled
        // the app even with a valid manual location chosen in the
        // picker.
        .sheet(isPresented: $showManualLocationPicker) {
            LocationPickerSheet(
                isPresented: $showManualLocationPicker,
                // GEN-3 X-13: the Current location row's CURRENT
                // badge reads the ACTUAL location state, never a
                // per-sheet constant — this gate sheet hardcoded
                // `false`, so the row's state followed the sheet
                // host instead of the selection in use.
                // RW-146: the marking reads the DISPLAYED truth
                // (superseding the X-13 feed of the selection
                // flag): what the app is actually showing.
                isUsingGPS: viewModel.displayedSourceIsGPS,
                currentPlaceName: viewModel.displayedSourceIsGPS ? nil : viewModel.displayedPlaceName,
                onUseCurrentLocation: {
                    viewModel.switchToGPS()
                    locationService.requestPermission()
                    // RW-162 G2: an explicit Current Location
                    // tap asks for a FRESH fix, never the
                    // manager's cached one.
                    locationService.requestFreshLocation()
                },
                onSelectLocation: { coordinate, name in
                    viewModel.setManualLocation(coordinate: coordinate, name: name)
                }
            )
            .presentationDetents([.medium, .large])
            .presentationDragIndicator(.visible)
        }
        .onChange(of: personalStore.mode) { _, _ in
            // RW-14: opt-in completed, photos deleted, or entitlement
            // changed underneath a live screen — re-resolve the hero
            // so the personal layer (or its absence) takes effect.
            viewModel.refreshHero()
        }
        .onChange(of: locationService.location) { _, newLocation in
            // A GPS fix governs only in GPS mode. In manual mode a
            // stray fix (e.g. one requested before the user picked a
            // place) must not overwrite the manual location's
            // weather — that overwrite was R-19's visible symptom.
            guard viewModel.isUsingGPS, let location = newLocation else { return }
            Task {
                await viewModel.fetchWeather(for: location)
            }
        }
        // RW-EMU-1: consume the published location error in GPS
        // mode (the service publishes locationFailureBucket in
        // the same write as locationError): the loading state
        // clears and the failure form above renders. Mirrors
        // onboarding's first-look consumption exactly.
        .onChange(of: locationService.locationFailureBucket) { _, bucket in
            guard bucket != nil, viewModel.isUsingGPS,
                  viewModel.weatherData == nil else { return }
            viewModel.isLoading = false
        }
        .onAppear {
            // RW-14: wire the personal-hero store into the view model
            // (it consults the store on every hero resolution).
            // "Make It Me" OFF (see MakeItMeAvailability): never wire
            // it — a nil personalStore is the view model's documented
            // personal-layer-off state, so heroes resolve pool-only.
            if MakeItMeAvailability.isEnabled {
                viewModel.personalStore = personalStore
            }
            // RW-6.8: honor the location choice made in onboarding. A
            // user who picked "Set a City Instead" meets the picker
            // directly — the choice was already made, so the permission
            // gate is not a surprise second ask. One-shot: the flag is
            // consumed here, and a restored manual location (a returning
            // user) skips it entirely.
            if UserDefaults.standard.string(forKey: "onboardingLocationChoice") == "manual",
               viewModel.restoredManualLocation == nil {
                UserDefaults.standard.removeObject(forKey: "onboardingLocationChoice")
                showManualLocationPicker = true
            }
            if let manual = viewModel.restoredManualLocation {
                // Saved-location-first launch (Android's contract):
                // fetch the restored manual location's weather; do
                // not request a GPS fix at all.
                Task {
                    await viewModel.fetchWeather(for: manual)
                }
            } else if locationService.authorizationStatus == .authorizedWhenInUse ||
               locationService.authorizationStatus == .authorizedAlways {
                // RW-EMU-1: through the single coalescing owner.
                locationService.ensureFix()
            }
        }
    }

    /// Refresh / retry for whichever location source is active:
    /// the manual location in manual mode, the GPS fix otherwise.
    private func refreshAppropriate() {
        Task {
            if viewModel.isUsingGPS {
                await viewModel.refresh(location: locationService.location)
            } else {
                await viewModel.refreshCurrent()
            }
        }
    }

    /// A manually chosen location with loaded weather bypasses the
    /// permission gates: the user declined (or hasn't granted) GPS
    /// but still has a working app.
    private var hasManualWeather: Bool {
        !viewModel.isUsingGPS && viewModel.weatherData != nil && viewModel.recommendation != nil
    }

    @ViewBuilder
    private var outfitView: some View {
        if let weather = viewModel.weatherData,
           let recommendation = viewModel.recommendation {
            WeatherOutfitView(
                viewModel: viewModel,
                locationService: locationService,
                weather: weather,
                recommendation: recommendation,
                onRefresh: {
                    refreshAppropriate()
                },
                onUseCurrentLocation: {
                    viewModel.switchToGPS()
                    // RW-162 G2: an explicit Current Location
                    // tap asks for a FRESH fix, never the
                    // manager's cached one.
                    locationService.requestFreshLocation()
                }
            )
        }
    }
}

#Preview {
    ContentView()
}
