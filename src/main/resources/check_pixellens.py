import numpy as np

image = np.zeros((96, 144, 3), dtype=np.uint8)
image[:, :48] = (255, 0, 0)
image[:, 48:96] = (0, 255, 0)
image[:, 96:] = (0, 0, 255)

print(image.shape)