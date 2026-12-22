import Foundation

public protocol MeshTransport: AnyObject {
    func broadcast(_ data: Data, excludingPeerID: String?)
}

public protocol MeshRouterDelegate: AnyObject {
    func didReceiveAudioPacket(_ packet: AirloomPacket, fromPeer peerID: String)
    func didReceiveControlPacket(_ packet: AirloomPacket, fromPeer peerID: String)
}
