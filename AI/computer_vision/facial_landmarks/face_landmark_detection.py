import mediapipe as mp

BaseOptions = mp.tasks.BaseOptions #BaseOptions – tells MediaPipe where the pretrained model is stored.
FaceLandmarker = mp.tasks.vision.FaceLandmarker #FaceLandmarker – loads the model and performs landmark detection.
FaceLandmarkerOptions = mp.tasks.vision.FaceLandmarkerOptions #FaceLandmarkerOptions – configures how the model should operate.
VisionRunningMode = mp.tasks.vision.RunningMode

import cv2
import time

options = FaceLandmarkerOptions(
    base_options = BaseOptions(
        model_asset_path = "AI/computer_vision/facial_landmarks/face_landmarker.task"
    ),
    running_mode = VisionRunningMode.VIDEO,
    num_faces = 5
)

detector = FaceLandmarker.create_from_options(options)

camera = cv2.VideoCapture(0) #VideoCapture(0) accesses your default webcam.

if not camera.isOpened():
    raise RuntimeError("Could not access webcam.")

while True:
    ret, frame = camera.read() #ret tells us whether frame capture succeeded.
    # frame contains the actual image.

    if not ret:
        print("Could not read webcam frame.")
        break

    rgb_frame = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
    # - OpenCV captures images in BGR format.
    # - MediaPipe expects an RGB image.

    mp_image = mp.Image(
        image_format = mp.ImageFormat.SRGB,
        data = rgb_frame
    )

    timestamp_ms = time.monotonic_ns() // 1_000_000 #Gets the current time in milliseconds. MediaPipe's VIDEO mode needs a timestamp for every frame.
    #time.monotonic_ns() provides a steadily increasing clock, which is suitable for MediaPipe's VIDEO mode.

    result = detector.detect_for_video(mp_image, timestamp_ms) #detect_for_video(): Sends the converted image to the pretrained Face Landmarker model.

    face_count = len(result.face_landmarks)

    cv2.putText(
        frame,
        f"Faces: {face_count}",
        (20, 40),
        cv2.FONT_HERSHEY_SIMPLEX,
        1,
        (0, 255, 0),
        2
    )

    for face_landmarks in result.face_landmarks:
        for landmark in face_landmarks:
            x = int(landmark.x * frame.shape[1])
            y = int(landmark.y * frame.shape[0])

            cv2.circle(frame, (x, y), 1, (0, 255, 0), -1)

    cv2.imshow("Media Pipe Landmarks", frame)

    if cv2.waitKey(1) & 0xFF == ord("q"):
        break

camera.release()
cv2.destroyAllWindows()
detector.close()
