import Foundation

public typealias BroadcastCallback = @convention(c) (UnsafePointer<UInt8>, Int, UnsafePointer<CChar>?) -> Void
public typealias AudioCallback = @convention(c) (UnsafePointer<UInt8>, Int, UInt32) -> Void

private final class AndroidBridgeHandler: MeshTransport, MeshRouterDelegate {
    var onBroadcast: BroadcastCallback?
    var onAudioReceived: AudioCallback?

    func broadcast(_ data: Data, excludingPeerID: String?) {
        data.withUnsafeBytes { rawBuf in
            guard let ptr = rawBuf.bindMemory(to: UInt8.self).baseAddress else { return }
            if let peer = excludingPeerID {
                peer.withCString { cStr in onBroadcast?(ptr, data.count, cStr) }
            } else {
                onBroadcast?(ptr, data.count, nil)
            }
        }
    }

    func didReceiveAudioPacket(_ packet: AirloomPacket, fromPeer peerID: String) {
        packet.payload.withUnsafeBytes { rawBuf in
            guard let ptr = rawBuf.bindMemory(to: UInt8.self).baseAddress else { return }
            onAudioReceived?(ptr, packet.payload.count, packet.senderID)
        }
    }

    func didReceiveControlPacket(_ packet: AirloomPacket, fromPeer peerID: String) {}
}

@MainActor private var sharedRouter: MeshRouter?
@MainActor private var bridgeHandler = AndroidBridgeHandler()

@_cdecl("airloom_init")
@MainActor
public func airloom_init(nodeID: UInt32, onBroadcast: BroadcastCallback?, onAudio: AudioCallback?) {
    bridgeHandler.onBroadcast = onBroadcast
    bridgeHandler.onAudioReceived = onAudio
    let router = MeshRouter(localNodeID: nodeID)
    router.transport = bridgeHandler
    router.delegate = bridgeHandler
    sharedRouter = router
}

@_cdecl("airloom_receive_bytes")
@MainActor
public func airloom_receive_bytes(bytesPtr: UnsafePointer<UInt8>, length: Int, peerIDPtr: UnsafePointer<CChar>) {
    let data = Data(bytes: bytesPtr, count: length)
    sharedRouter?.handleIncomingData(data, fromPeer: String(cString: peerIDPtr))
}

@_cdecl("airloom_send_voice")
@MainActor
public func airloom_send_voice(bytesPtr: UnsafePointer<UInt8>, length: Int, maxHops: UInt8) {
    let payload = Data(bytes: bytesPtr, count: length)
    sharedRouter?.sendLocal(type: .voice, payload: payload, maxHops: maxHops)
}
