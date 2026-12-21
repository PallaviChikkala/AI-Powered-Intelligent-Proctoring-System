from AI.computer_vision.object_detection.phone_detection import (
    _SharedObjectDetector,
)

detector = _SharedObjectDetector()

print("Available:", detector.available)
print("Status:", detector.status_message)

detector.close()