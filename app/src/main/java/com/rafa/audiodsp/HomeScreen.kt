package com.rafa.audiodsp

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun DspHomeScreen(viewModel: DspViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(containerColor = ConsolePalette.Background) { insets ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .background(ConsolePalette.Background)
        ) {
            val compact = maxWidth < 720.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ConsoleHeader(
                    masterOn = state.masterOn,
                    deviceLabel = "${state.output.deviceName} · ${state.activeDeviceType.shortLabel}",
                    engineReady = state.engineInitialized,
                    onMasterToggle = { viewModel.toggleMaster() },
                    compact = compact
                )
                if (state.statusMessage != null) {
                    StatusBanner(state.statusMessage, state.statusIsError)
                }
                RackTabBar(
                    selected = state.selectedRack,
                    onSelect = { viewModel.selectRack(it) },
                    compact = compact
                )
                when (state.selectedRack) {
                    RackId.EQ -> Rack1EqScreen(
                        state = state,
                        onPreampChange = { viewModel.setPreampDb(it) },
                        onBandChange = { index, gain -> viewModel.setBandGain(index, gain) },
                        onBandReset = { viewModel.resetBand(it) },
                        onPaintRange = { fi, fg, ti, tg -> viewModel.paintCurve(fi, fg, ti, tg) },
                        onResetFlat = { viewModel.resetFlat() },
                        onBypassToggle = { viewModel.setEqBypass(!state.eqBypass) },
                        onCurveModeChange = { viewModel.setCurveMode(it) },
                        compact = compact,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )

                    RackId.DYNAMICS -> Rack2DynamicsScreen(
                        state = state,
                        onUpdateMbc = { transform -> viewModel.updateMbc(transform) },
                        onUpdateLimiter = { transform -> viewModel.updateLimiter(transform) },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )

                    RackId.FX -> Rack3FxScreen(
                        state = state,
                        onUpdateFx = { transform -> viewModel.updateFx(transform) },
                        onBypassToggle = { viewModel.setFxBypass(!state.fx.bypass) },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )

                    RackId.PRESETS -> Rack4PresetScreen(
                        state = state,
                        viewModel = viewModel,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )

                    RackId.ANALYZER -> Rack5AnalyzerScreen(
                        state = state,
                        viewModel = viewModel,
                        compact = compact,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }
        }
    }
}
