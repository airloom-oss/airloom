import Foundation

public final class MeshRouter {
    public let localNodeID: UInt32
    public weak var transport: MeshTransport?
    public weak var delegate: MeshRouterDelegate?

    private var seenPacketIDs: Set<UInt64> = []
    private var packetOrder: [UInt64] = []
    private let maxCacheSize = 500

    public init(localNodeID: UInt32 = UInt32.random(in: 1...UInt32.max)) {
        self.localNodeID = localNodeID
    }

    public func sendLocal(type: PacketType, payload: Data, maxHops: UInt8 = 3) {
        let packet = AirloomPacket(senderID: localNodeID, ttl: maxHops, type: type, payload: payload)
        markAsSeen(packet.id)
        transport?.broadcast(packet.encode(), excludingPeerID: nil)
    }

    public func handleIncomingData(_ data: Data, fromPeer peerID: String) {
        guard var packet = AirloomPacket.decode(from: data) else { return }

        // 1. Drop duplicates or packets we originally sent
        guard packet.senderID != localNodeID, !seenPacketIDs.contains(packet.id) else {
            return
        }
        markAsSeen(packet.id)

        // 2. Deliver payload to local phone (e.g., play audio)
        switch packet.type {
        case .voice:
            delegate?.didReceiveAudioPacket(packet, fromPeer: peerID)
        case .ping, .location:
            delegate?.didReceiveControlPacket(packet, fromPeer: peerID)
        }

        // 3. Relay to other nearby phones if hops remain
        if packet.ttl > 1 {
            packet.ttl -= 1
            transport?.broadcast(packet.encode(), excludingPeerID: peerID)
        }
    }

    private func markAsSeen(_ id: UInt64) {
        seenPacketIDs.insert(id)
        packetOrder.append(id)
        if packetOrder.count > maxCacheSize {
            let oldest = packetOrder.removeFirst()
            seenPacketIDs.remove(oldest)
        }
    }
}
