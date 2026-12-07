import SwiftUI

struct ContentView: View {
    @StateObject private var monitor = SystemMonitorIOS()

    var body: some View {
        ScrollView {
            VStack(alignment: .trailing, spacing: 14) {
                Text("⚡ ACGBOOST")
                    .font(.system(size: 28, weight: .heavy))
                    .foregroundColor(Color(red: 0, green: 0.9, blue: 1))
                Text("Thanks To : KepinUajaBro")
                    .font(.caption)
                    .foregroundColor(.gray)

                GroupBox {
                    VStack(alignment: .trailing, spacing: 6) {
                        Text("Internet: \(monitor.networkType)")
                            .font(.headline)
                        Text(String(format: "↓ %.2f Mbps  •  ↑ %.2f Mbps", monitor.downMbps, monitor.upMbps))
                            .font(.subheadline)
                            .foregroundColor(.green)
                    }
                    .frame(maxWidth: .infinity, alignment: .trailing)
                }

                GroupBox {
                    VStack(alignment: .trailing, spacing: 6) {
                        Text("FPS: \(monitor.fps) FPS  •  Suhu: \(monitor.thermalLabel)")
                        Text(String(format: "RAM App/Device: %.2f / %.2f GB", monitor.ramUsedGb, monitor.ramTotalGb))
                        Text(String(format: "Storage: %.1f / %.1f GB", monitor.storageUsedGb, monitor.storageTotalGb))
                        Text("CPU Cores: \(ProcessInfo.processInfo.processorCount) Core")
                    }
                    .frame(maxWidth: .infinity, alignment: .trailing)
                }

                Toggle("Gaming Mode (Auto Clear 7m)", isOn: $monitor.gamingMode)
                    .padding(.vertical, 6)

                Button("Bersihkan Cache Sekarang") {
                    monitor.clearCache()
                }
                .buttonStyle(.borderedProminent)
                .frame(maxWidth: .infinity)
            }
            .padding()
        }
        .background(Color.black.ignoresSafeArea())
    }
}
