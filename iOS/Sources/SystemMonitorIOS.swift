import Foundation
import Network
import QuartzCore
import UIKit
import Darwin

final class SystemMonitorIOS: ObservableObject {
    @Published var fps: Int = 60
    @Published var ramUsedGb: Double = 0
    @Published var ramTotalGb: Double = 0
    @Published var storageUsedGb: Double = 0
    @Published var storageTotalGb: Double = 0
    @Published var networkType: String = "Mendeteksi..."
    @Published var downMbps: Double = 0
    @Published var upMbps: Double = 0
    @Published var thermalLabel: String = "Normal"
    @Published var autoClearRemaining: Int = 420
    @Published var gamingMode: Bool = true

    private let pathMonitor = NWPathMonitor()
    private var displayLink: CADisplayLink?
    private var frameCount = 0
    private var lastFrameTime: CFTimeInterval = 0
    private var lastBytesIn: UInt64 = 0
    private var lastBytesOut: UInt64 = 0
    private var lastNetTime: Date = Date()
    private var timer: Timer?

    init() {
        startNetworkMonitor()
        startFpsMonitor()
        timer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
            self?.sampleStats()
        }
        sampleStats()
    }

    private func startNetworkMonitor() {
        pathMonitor.pathUpdateHandler = { [weak self] path in
            DispatchQueue.main.async {
                if path.status != .satisfied {
                    self?.networkType = "Offline"
                } else if path.usesInterfaceType(.wifi) {
                    self?.networkType = "Wi-Fi Aktif"
                } else if path.usesInterfaceType(.cellular) {
                    self?.networkType = "Paketan Seluler Aktif"
                } else {
                    self?.networkType = "Terhubung"
                }
            }
        }
        pathMonitor.start(queue: DispatchQueue.global(qos: .background))
    }

    private func startFpsMonitor() {
        displayLink = CADisplayLink(target: self, selector: #selector(onFrame(_:)))
        displayLink?.add(to: .main, forMode: .common)
    }

    @objc private func onFrame(_ link: CADisplayLink) {
        if lastFrameTime == 0 { lastFrameTime = link.timestamp }
        frameCount += 1
        let elapsed = link.timestamp - lastFrameTime
        if elapsed >= 1.0 {
            fps = min(120, max(1, Int(Double(frameCount) / elapsed)))
            frameCount = 0
            lastFrameTime = link.timestamp
        }
    }

    func sampleStats() {
        // Real RAM
        ramTotalGb = Double(ProcessInfo.processInfo.physicalMemory) / (1024 * 1024 * 1024)
        var info = mach_task_basic_info()
        var count = mach_msg_type_number_t(MemoryLayout<mach_task_basic_info>.size) / 4
        let kerr: kern_return_t = withUnsafeMutablePointer(to: &info) {
            $0.withMemoryRebound(to: integer_t.self, capacity: 1) {
                task_info(mach_task_self_, task_flavor_t(MACH_TASK_BASIC_INFO), $0, &count)
            }
        }
        if kerr == KERN_SUCCESS {
            ramUsedGb = Double(info.resident_size) / (1024 * 1024 * 1024)
        }

        // Real Storage
        if let attrs = try? FileManager.default.attributesOfFileSystem(forPath: NSHomeDirectory()),
           let total = attrs[.systemSize] as? NSNumber,
           let free = attrs[.systemFreeSize] as? NSNumber {
            let tGb = total.doubleValue / (1024 * 1024 * 1024)
            let fGb = free.doubleValue / (1024 * 1024 * 1024)
            storageTotalGb = tGb
            storageUsedGb = max(0, tGb - fGb)
        }

        // Real Thermal State
        switch ProcessInfo.processInfo.thermalState {
        case .nominal: thermalLabel = "Normal"
        case .fair: thermalLabel = "Hangat"
        case .serious: thermalLabel = "Panas"
        case .critical: thermalLabel = "Sangat Panas"
        @unknown default: thermalLabel = "Normal"
        }

        // Real Network Bytes Delta
        let (rx, tx) = readInterfaceBytes()
        let now = Date()
        let dt = max(0.25, now.timeIntervalSince(lastNetTime))
        if lastBytesIn > 0 && rx >= lastBytesIn {
            downMbps = (Double(rx - lastBytesIn) * 8.0 / dt) / 1_000_000.0
        }
        if lastBytesOut > 0 && tx >= lastBytesOut {
            upMbps = (Double(tx - lastBytesOut) * 8.0 / dt) / 1_000_000.0
        }
        lastBytesIn = rx
        lastBytesOut = tx
        lastNetTime = now

        if gamingMode {
            autoClearRemaining -= 1
            if autoClearRemaining <= 0 {
                clearCache()
            }
        }
    }

    func clearCache() {
        URLCache.shared.removeAllCachedResponses()
        autoClearRemaining = 420
    }

    private func readInterfaceBytes() -> (UInt64, UInt64) {
        var ifaddr: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifaddr) == 0, let firstAddr = ifaddr else { return (0, 0) }
        defer { freeifaddrs(ifaddr) }

        var totalIn: UInt64 = 0
        var totalOut: UInt64 = 0
        var ptr: UnsafeMutablePointer<ifaddrs>? = firstAddr
        while let current = ptr {
            if let data = current.pointee.ifa_data?.assumingMemoryBound(to: if_data.self) {
                totalIn += UInt64(data.pointee.ifi_ibytes)
                totalOut += UInt64(data.pointee.ifi_obytes)
            }
            ptr = current.pointee.ifa_next
        }
        return (totalIn, totalOut)
    }
}
