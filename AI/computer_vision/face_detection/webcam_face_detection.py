import cv2

face_cascade = cv2.CascadeClassifier( #loads the detector.
    cv2.data.haarcascades + "haarcascade_frontalface_default.xml" #provides the directory containing OpenCV's built-in Haar Cascade files.
) #uses patterns in image intensity to identify objects such as faces
# the file haarcascade_frontalface_default.xml contains a pretrained face detector.

if face_cascade.empty(): #empty() checks whether the classifier was loaded successfully.
    raise RuntimeError("Could not load face detection model.")
# raise RuntimeError() stops execution and reports an error if the model wasn't loaded.
# This is called error handling.

camera = cv2.VideoCapture(0) #VideoCapture() accesses a camera.

if not camera.isOpened(): #isOpened() checks whether OpenCV successfully accessed the camera.
    camera.release()
    raise RuntimeError("Could not access webcam.")

print("Face detection started. Press Q to quit.")

while True:
    ret, frame = camera.read()
#camera.read() returns two values:
# Variable	Meaning
# ret	   Whether the frame was captured successfully
# frame	   The actual image captured by the webcam
# If ret is False, the frame wasn't captured correctly.

    if not ret:
        print("Could not read webcam frame.")
        break

    gray = cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY) #cv2.cvtColor() performs colour conversion.
# cv2.COLOR_BGR2GRAY specifies the conversion type.

    faces = face_cascade.detectMultiScale(
        gray,  #Input grayscale image
        scaleFactor = 1.1,  #Image pyramid scaling between detection passes
        minNeighbors = 5,  #Controls how many neighbouring detections are needed to retain a candidate
        minSize = (50,50)  #Ignores detected regions smaller than 50 × 50 pixels
    )

#Every detected face has: x,y,w,h
# Where:
#   x: Horizontal starting coordinate.
#   y: Vertical starting coordinate.
#   w: Width of the detected face.
#   h: Height of the detected face.

    for(x,y,w,h) in faces:
        cv2.rectangle(
            frame,
            (x,y),  #Top-left corner
            (x + w, y + h),  #Bottom-right corner
            (0, 255, 0),  #Green colour in BGR format.
            2   #Rectangle thickness in pixels
        )


        cv2.putText(  #cv2.putText() is used to write text on an image.
            frame,
            "Face Detected",
            (x, y - 10),
            cv2.FONT_HERSHEY_SIMPLEX,
            0.7,
            (0, 255, 0),
            2
        )

    window_name = "AI-Powered-Intelligent-Proctoring-System -- Face Detection"

    cv2.imshow(window_name, frame)  #This displays the processed frame in a separate window.

    key = cv2.waitKey(1) & 0xFF

    if key == ord("q") or key == ord("Q"):
        print("Exiting...")
        break
# This waits for keyboard input

camera.release() #release() frees the webcam
cv2.destroyAllWindows() #closes all OpenCV windows
