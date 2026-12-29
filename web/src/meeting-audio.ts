import { gather } from './calls'

export type Attendee = { handle: string; session: string; description?: string }

// Each pair negotiates once. The lower session id offers, even on simultaneous joins.
export class MeetingAudio {
  private peers = new Map<string, RTCPeerConnection>()
  private mic?: MediaStreamTrack
  private closed = false
  private outgoing: Record<string, string> = {}

  constructor(
    private session: string,
    private stream: (id: string, media: MediaStream) => void,
    private problem: (message: string) => void,
  ) {}

  descriptions() {
    const result = this.outgoing
    this.outgoing = {}
    return result
  }

  async microphone(enabled: boolean) {
    if (enabled && !this.mic) {
      const input = await navigator.mediaDevices.getUserMedia({ audio: true })
      const track = input.getAudioTracks()[0]
      if (this.closed) {
        track.stop()
        return
      }
      track.enabled = false
      track.onended = () => this.problem('Microphone disconnected. Leave and rejoin to reconnect.')
      try {
        await Promise.all(
          Array.from(this.peers.values(), (pc) => pc.getSenders()[0]?.replaceTrack(track)),
        )
        if (this.closed) return track.stop()
        this.mic = track
      } catch (error) {
        track.stop()
        throw error
      }
    }
    if (this.mic) this.mic.enabled = enabled
  }

  sync(people: Attendee[]) {
    for (const [id, pc] of this.peers) {
      if (people.some((person) => person.session === id)) continue
      this.peers.delete(id)
      delete this.outgoing[id]
      pc.close()
    }
    for (const person of people) {
      void this.connect(person).catch(() => {
        if (this.peers.has(person.session))
          this.problem('Audio connection failed. Leave and rejoin to retry.')
      })
    }
  }

  private async connect({ session: id, description }: Attendee) {
    const existing = this.peers.get(id)
    if (existing) {
      if (description && existing.signalingState === 'have-local-offer')
        await existing.setRemoteDescription({ type: 'answer', sdp: description })
      return
    }
    if (id < this.session && !description) return
    const pc = new RTCPeerConnection()
    this.peers.set(id, pc)
    pc.ontrack = ({ track }) => this.stream(id, new MediaStream([track]))
    pc.onconnectionstatechange = () => {
      if (pc.connectionState === 'failed')
        this.problem('Audio connection lost. Leave and rejoin to retry.')
    }
    if (id < this.session) {
      await pc.setRemoteDescription({ type: 'offer', sdp: description })
      pc.getTransceivers()[0].direction = 'sendrecv'
    } else pc.addTransceiver('audio', { direction: 'sendrecv' })
    if (this.mic) await pc.getSenders()[0].replaceTrack(this.mic)
    const sdp = await gather(pc)
    if (this.peers.get(id) === pc) this.outgoing[id] = sdp
  }

  close() {
    this.closed = true
    this.mic?.stop()
    for (const pc of this.peers.values()) pc.close()
    this.peers.clear()
  }
}
