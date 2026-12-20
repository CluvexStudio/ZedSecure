import Darwin
import Foundation
import ZedShared

final class AetherLines {
    static let shared = AetherLines()

    private let lock = NSLock()
    private var sink: IosTextCallback?
    private var original: Int32 = -1
    private var started = false

    func begin(_ callback: IosTextCallback) {
        lock.lock()
        sink = callback
        lock.unlock()
        startIfNeeded()
    }

    func end() {
        lock.lock()
        sink = nil
        lock.unlock()
    }

    private func startIfNeeded() {
        lock.lock()
        defer { lock.unlock() }
        guard !started else { return }
        var fds: [Int32] = [0, 0]
        guard pipe(&fds) == 0 else { return }
        let saved = dup(STDERR_FILENO)
        guard saved >= 0, dup2(fds[1], STDERR_FILENO) >= 0 else {
            close(fds[0])
            close(fds[1])
            if saved >= 0 { close(saved) }
            return
        }
        close(fds[1])
        setvbuf(stderr, nil, _IONBF, 0)
        original = saved
        started = true
        let reader = fds[0]
        let thread = Thread { [weak self] in self?.pump(reader) }
        thread.name = "aether-lines"
        thread.start()
    }

    private func pump(_ reader: Int32) {
        var pending = Data()
        var chunk = [UInt8](repeating: 0, count: 8192)
        while true {
            let count = Darwin.read(reader, &chunk, chunk.count)
            if count <= 0 { break }
            if original >= 0 { _ = chunk.withUnsafeBytes { Darwin.write(original, $0.baseAddress, count) } }
            pending.append(contentsOf: chunk[0..<count])
            while let newline = pending.firstIndex(of: 10) {
                let line = pending[pending.startIndex..<newline]
                pending.removeSubrange(pending.startIndex...newline)
                if let text = String(data: line, encoding: .utf8) { deliver(text) }
            }
        }
    }

    private func deliver(_ text: String) {
        lock.lock()
        let target = sink
        lock.unlock()
        target?.done(text: text)
    }
}
