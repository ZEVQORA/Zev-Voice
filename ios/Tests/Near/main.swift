import Foundation
import ZevCore
import ZevNear

// The recogniser inside the iPhone simulator, with no server: one real sentence, then the time and memory it took. Built and
// run by .github/workflows/ios.yml; not part of the app. Arguments: the folder of the models, the sentence as a WAV file.
func footprint() -> Double {
    var info = task_vm_info_data_t(), n = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<natural_t>.size)
    let ok = withUnsafeMutablePointer(to: &info) { $0.withMemoryRebound(to: integer_t.self, capacity: Int(n)) { task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &n) } }
    return ok == KERN_SUCCESS ? Double(info.phys_footprint) / 1e6 : -1
}
let native = Native(URL(fileURLWithPath: CommandLine.arguments[1])), wav = try! Data(contentsOf: URL(fileURLWithPath: CommandLine.arguments[2]))
let sound = wav.dropFirst(44).withUnsafeBytes { Array($0.bindMemory(to: Int16.self)) }, before = footprint()
let done = DispatchSemaphore(value: 0)
Task.detached {
    let s = Speech(phone: { native.take("", "") }, mode: .phone) { _ in fatalError("the server was asked") }
    for at in stride(from: 0, to: sound.count, by: 1600) { s.hear(Array(sound[at..<min(at + 1600, sound.count)])); usleep(100_000) }
    s.end(); let from = Date()
    do { let text = try await s.answer().text; print("simulator: \(Int(Date().timeIntervalSince(from) * 1000)) ms after the last sound, \(Int(before)) → \(Int(footprint())) MB: \(text)"); exit(text.contains("дүрслэлийг харуулах") ? 0 : 1) } catch { print("failed: \(error)"); exit(1) }
}
done.wait()
